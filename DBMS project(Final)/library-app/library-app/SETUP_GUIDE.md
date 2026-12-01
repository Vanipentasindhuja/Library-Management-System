# Library Management System: Setup and Run Guide

Stack (from your professor's links): **Spring Boot** (backend) + **Thymeleaf** (HTML pages) + **JdbcTemplate** (Java to MySQL) + **MySQL**.

## Why this design
- **Spring Boot**: starts a web server with one click, so there is no separate server to install.
- **Thymeleaf**: the Java controller fills data into normal HTML files, so you only need basic HTML.
- **JdbcTemplate**: you write plain SQL, which suits a DBMS course. Your triggers do the rule checking, and the app just shows the trigger's error message.
- **Session + interceptor**: after login the server remembers the user's portal role. Borrower accounts get 403 on staff URLs, and staff accounts cannot access borrower pages.
- **BCrypt**: bootstrap passwords are stored as hashes, never as plain text. Initial accounts are provisioned only from environment variables.
- **`?` placeholders in all SQL**: prevents SQL injection.

## Step 1: Install tools (one time)
| Tool | Link | Check |
|---|---|---|
| JDK 25 (Temurin) | https://adoptium.net/temurin/releases/?version=25 | open a new terminal and run `java -version` |
| IntelliJ IDEA (has Maven built in) | https://www.jetbrains.com/idea/download/ | opens |
| MySQL Server + Workbench (you already have these) | https://dev.mysql.com/downloads/ | Workbench connects |

## Step 2: Prepare the database
For a fresh database, run these steps in order:
1. Run `sqlsource/createschema.sql` in MySQL Workbench. **This drops and recreates the database**, so do not run it if you need to keep existing data.
2. Load the CSV files from `Library_Management_Large_Dataset (2)/Library_Management_Large_Dataset`. Install that folder's Python requirements with `pip install -r requirements.txt`, then run `load_csv.py`; it prompts for the MySQL password.
3. Run `sqlsource/reconcileseed.sql` to synchronize copy statuses with the imported issue history.
4. Run `sqlsource/createtrigger.sql` to install the current issue, return, reservation, and borrowing-suspension rules. Reference books may be issued only to Faculty and are due the next calendar day. The confirmed lost-book charge is catalog `BOOK.Price` plus 10% of the ₹1-per-day late fine accrued through the loss date.
5. The canonical schema declares generated primary keys for books, authors, copies, vendors, and acquisitions. `sql/04_auto_generated_library_ids.sql` remains a read-only check. If `sql/verify.sql` reports any of these IDs as not `AUTO_INCREMENT`, test `sql/10_restore_generated_ids_test.sql` on a disposable copy first. It temporarily drops/recreates incoming foreign keys; every DDL statement is schema-qualified to the test schema. MySQL DDL auto-commits, so back up the disposable schema before running the migration. The production migration is based on the observed `Library_Management_System` foreign keys, but apply it only after the test migration and all four staff procurement forms succeed on the disposable database, and after creating a fresh verified production backup. For an older database without receipt tracking, separately review the additive `sql/05_acquisition_receiving_and_copy_ids.sql` migration before applying it.
6. Fine payments are demo-only simulated records. `sql/07_workflow_features.sql` creates payment history, reservation holds, email outbox, and audit support, and modifies the copy-status check and reservation index. Back up the database and test this migration on a disposable copy before considering it for a populated database.
7. After migration 07, `sql/08_member_email_preferences.sql` adds email opt-in preferences (default OFF) and retry timestamps. It preserves member records and existing outbox rows. Test on a disposable copy first.
8. If reservation holds are enabled, run `sql/09_reservation_hold_enforcement.sql` after migrations 07 and 08. It installs triggers that make a ready hold block issue to another member, reject holds for unavailable copies, and prevent a held copy from being marked damaged or lost. It also replaces `trg_reservation` with a hold-aware version so a copy that is only physically available because it is on a ready hold does not block a new queue entry. It adds functional unique indexes `uq_hold_ready_copy` and `uq_hold_ready_reservation`, so concurrent requests cannot create duplicate ready holds, and `uq_open_issue_copy`, so concurrent raw inserts cannot create two open loans for one copy. Stored generated columns were not used because MySQL 8.0.46 rejects them on a table that also has foreign keys and CHECK constraints (`ERROR 1215`). Run the three preflight `SELECT` statements at the top of the migration first; all must return zero rows. If any returns rows, stop and resolve the duplicates on the disposable copy before continuing. It is additive and does not change existing rows. Test it on the disposable schema first.

If the database is already loaded, skip the schema and CSV steps. Before choosing a migration for a populated database, run the read-only `sql/verify.sql` in MySQL Workbench and confirm required columns and generated-ID settings against the actual schema. Stop and investigate any `MISSING` result. If generated IDs are missing, test the repair only on a restored disposable database; verify the production backup before applying `sql/10_restore_generated_ids.sql`. Never hand-edit or renumber IDs. Reinstall triggers when their SQL changes so database-enforced rules, including the Reference-book restriction, are current. The `USER_ACCOUNT` table is created automatically when the app starts; `sql/02_user_account.sql` is for the report and ER diagram.

### Safely checking workflow migrations

Do not run `sqlsource/createschema.sql`, reload CSVs, or test a migration against the only populated database.

1. In MySQL Workbench, use **Server > Data Export**, select the library database, choose **Export to Self-Contained File**, and export a complete backup. Confirm that the export finishes and the file exists.
2. Restore that backup to a separate disposable schema, for example `Library_Management_System_test`. Use the provided `sql/07_workflow_features_test.sql`, `sql/08_member_email_preferences_test.sql`, and `sql/09_reservation_hold_enforcement_test.sql` variants, or in temporary copies change only the initial `USE Library_Management_System;` to `USE Library_Management_System_test;`. Keep the project migration files unchanged.
3. Before migration 07, record row counts for `BOOK`, `COPY`, `ACQUISITION`, `ISSUE_RECORD`, `FINE`, and `RESERVATION`. Run temporary migration 07, then temporary migration 08, then temporary migration 09, on the disposable schema only. Run the three migration-09 preflight queries before its index statements; all must return zero rows.
4. Verify those six original row counts are unchanged; confirm the copy status check includes `Damaged`, and that `RESERVATION_HOLD`, `SIMULATED_FINE_PAYMENT`, `MEMBER_NOTIFICATION_PREFERENCE`, and `EMAIL_OUTBOX.Last_Attempt_At` exist. On a first application, the new preference table should be empty, so no existing member is opted in automatically; if it already existed, verify its rows are unchanged.
5. Verify migration 09 created all three functional unique indexes and all four triggers, including the hold-aware replacement for `trg_reservation`:
   ```sql
   SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, EXPRESSION
   FROM INFORMATION_SCHEMA.STATISTICS
   WHERE TABLE_SCHEMA=DATABASE()
     AND INDEX_NAME IN ('uq_hold_ready_copy','uq_hold_ready_reservation','uq_open_issue_copy');

   SHOW TRIGGERS
   WHERE `Trigger` IN ('trg_issue_hold_validation',
                       'trg_reservation_hold_validation',
                       'trg_copy_hold_status_guard',
                       'trg_reservation');
   ```
   Expected: three `NON_UNIQUE=0` indexes and four triggers. A successful `mvn clean test` does **not** prove these objects exist.
6. If any step fails or counts differ, do not run any migration on the populated database. Discard and recreate only the disposable test schema from the backup, then investigate the error. Keep the original database untouched.
7. Only after the copy test succeeds should the migrations be reviewed for the actual database. Migration 07 changes a check constraint and a reservation index, so it is not merely a table-creation script; migration 09 adds triggers and functional unique indexes that affect issue and copy-condition workflows.
8. If the read-only `sql/verify.sql` reports `PRESENT - NOT AUTO_INCREMENT` for any generated key, first restore a fresh backup to the disposable schema. Inspect its inbound foreign keys and compare them to the assumptions in `sql/10_restore_generated_ids_test.sql` before running it. Confirm all five IDs report `PASS`, original row counts and maximum IDs remain identical, and book/vendor/acquisition/receipt forms work against that test schema. The production migration is based on the observed `Library_Management_System` FK metadata; run it only after a fresh backup is verified. It includes a 12-relationship orphan check before the ALTERs. If any orphan count is nonzero or any statement errors, stop; MySQL commits each DDL statement, so restore the backup before any retry.
9. Password recovery requires additive migration `sql/12_password_recovery_tokens_test.sql` on the test database, followed by `sql/12_password_recovery_tokens.sql` on the production database only after test verification and backup. Passwords are never stored in reset links; only a one-time SHA-256 token digest is stored, expiring after 30 minutes. Member self-service password change works without this migration.
   In Workbench, select the `Library_Management_System_test` connection/schema, open `sql/12_password_recovery_tokens_test.sql`, and execute the whole script. Confirm the result lists `PASSWORD_RESET_TOKEN`. Do not run the production variant until you have tested password reset on the test schema and made a fresh verified production backup.

### Latest application test run

- `mvn clean test`: **PASS**, 74 tests, 0 failures, 0 errors, 0 skipped.
- These are automated mocked tests. They do not prove live database migrations, procurement forms on MySQL, Gmail delivery, or browser behavior.
- The application has not been started in this final verification pass because the datasource defaults to the populated database. Set `DB_URL` to `Library_Management_System_test` before starting it for manual workflow checks.
- Staff can search issue records by issue ID, member ID/name, or book title. Adding a catalog record that matches all book fields and normalized author names is blocked; existing duplicate catalog rows are left untouched.
- Reservation-ready email includes the book title and two-day pickup deadline. Due reminders are queued one day before the due date; unpaid fine reminders are queued monthly on the first. Members must opt in and have a valid registered email; Gmail SMTP must be configured for delivery.

### Live verification recorded on 2026-10-31
- Disposable schema: `Library_Management_System_test`; MySQL 8.0.46.
- Migrations `07`, `08`, and `09` applied successfully. Existing counts stayed unchanged: `MEMBER` 502, `BOOK` 161, `COPY` 477, `ISSUE_RECORD` 4580, `FINE` 2515, `RESERVATION` 50, `RESERVATION_HOLD` 0.
- `MySqlReservationIntegrationIT`: **13 tests, 0 failures/errors/skips** when `MYSQL_IT_URL`, `MYSQL_IT_USERNAME`, and `MYSQL_IT_PASSWORD` point only at the disposable schema.
- The live suite covers trigger rules, duplicate holds, expiry and next allocation, wrong-member pickup, cancellation, damaged/lost rejection, return allocation, duplicate reservations, simultaneous allocation, simultaneous raw issue inserts, and local SMTP capture.
- Local SMTP capture marked the outbox row `Sent` and received the expected message; Gmail authentication, external delivery, and inbox receipt remain unverified.
- The original populated database was not opened, migrated, or changed.

## Step 3: Open the project
1. IntelliJ: **File > Open**, select the `library-app` folder (the one containing `pom.xml`), click **Trust Project**.
2. Wait for the progress bar (bottom right) to finish. Maven is downloading libraries, which needs internet and can take a few minutes.
3. If IntelliJ asks for an SDK: **File > Project Structure > Project > SDK**, choose JDK 25.

## Step 4: Configure MySQL credentials
Set `DB_USERNAME` and `DB_PASSWORD` in the environment used to launch the app. The password is not stored in `application.properties`.

In Windows CMD, set them in the same terminal window that you use to start Maven:

```cmd
set "DB_URL=jdbc:mysql://localhost:3306/Library_Management_System?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata"
set "DB_USERNAME=root"
set "DB_PASSWORD=YOUR_MYSQL_PASSWORD"
```

For **all form testing after the generated-ID test migration**, change the URL to the test schema and start Maven from that same terminal. Do not rely on the default URL: it points to the populated database. In IntelliJ, open **Run > Edit Configurations > LibraryApplication > Environment variables** and set:

```text
DB_URL=jdbc:mysql://localhost:3306/Library_Management_System_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USERNAME=root
DB_PASSWORD=YOUR_MYSQL_PASSWORD
```

On startup, the console prints `Library application database schema: ...`. Before trying Add Book, Vendors, Acquisitions, or receiving copies, confirm it says `library_management_system_test` (capitalization may vary on Windows). If it says `library_management_system`, stop the app and correct its run configuration; the populated schema still lacks generated IDs until its carefully backed-up migration is applied.

Replace `root` and `YOUR_MYSQL_PASSWORD` with the MySQL account configured on your computer. If that account has no password, use `set "DB_PASSWORD="`; otherwise, do not leave the password unset. Do not paste the real password into chat, source files, screenshots, or shared logs.

## Step 5: Run
The `MEMBER` table is the borrower identity for students, faculty, and other member categories. A borrower account links to an existing `MEMBER.Member_ID`; it does not require a matching `STUDENT` row. The persisted `USER_ACCOUNT.Role='student'` value is the existing borrower-portal permission name, not a claim that the person is a student subtype. Staff accounts separately link to `LIBRARY_STAFF.Employee_ID`.

For a fresh database, configure initial staff and/or borrower accounts in your IDE's run-configuration environment or a private environment configuration excluded from source control:

| Environment variable | Purpose |
|---|---|
| `LIBRARY_BOOTSTRAP_STAFF_USERNAME` | Username for the initial staff account |
| `LIBRARY_BOOTSTRAP_STAFF_PASSWORD` | Password for the initial staff account |
| `LIBRARY_BOOTSTRAP_STAFF_EMPLOYEE_ID` | Existing `LIBRARY_STAFF.Employee_ID` to link |
| `LIBRARY_BOOTSTRAP_MEMBER_USERNAME` | Username for the initial borrower account |
| `LIBRARY_BOOTSTRAP_MEMBER_PASSWORD` | Password for the initial borrower account |
| `LIBRARY_BOOTSTRAP_MEMBER_ID` | Existing `MEMBER.Member_ID` to link |

The staff and member bootstrap groups are independent. Leave all three variables for a role unset to skip that role; if any one is set, all three are required. The configured IDs must already exist in the corresponding table. The previous `LIBRARY_BOOTSTRAP_STUDENT_USERNAME`, `LIBRARY_BOOTSTRAP_STUDENT_PASSWORD`, and `LIBRARY_BOOTSTRAP_STUDENT_MEMBER_ID` names remain supported. Bootstrap is safe to rerun: existing usernames and passwords are left unchanged. Do not put passwords in source files, screenshots, or logs.

After a staff account is available, staff can open **Member management** and use **Create login for an existing borrower** to provision a borrower account for an existing Student, Faculty, Research Scholar, or Staff-category member. Enter the exact institution-assigned `MEMBER.Member_ID`; the application verifies the member and prevents a second account for that member or a duplicate username. Communicate the initial password to the borrower securely; do not send it through chat or include it in project files.

For library email, create a Gmail app password for the dedicated sender account if Google requires one. Set these values in the same Windows CMD window used to run Maven:

```cmd
set "LIBRARY_MAIL_USERNAME=your_email@gmail.com"
set "LIBRARY_MAIL_FROM=your_email@gmail.com"
set "LIBRARY_MAIL_PASSWORD=YOUR_NEW_GMAIL_APP_PASSWORD"
set "LIBRARY_PUBLIC_BASE_URL=http://localhost:8080"
```

Replace the placeholder locally; never send the app password in chat, place it in source/config files, or commit it. The app uses `smtp.gmail.com:587`, SMTP authentication, and STARTTLS. If the mail username or password is absent, email delivery remains disabled, the app still runs, and the startup log reports that email is not configured. Members must opt in under **Email Preferences**; existing members are opted out by default. Due reminders are queued at 9:00 AM India time one calendar day before the due date. Reservation holds expire after a two-calendar-day pickup window. Emails are queued only for valid registered addresses and delivered asynchronously; a successful SMTP send does not prove inbox delivery.
Unpaid fine reminder emails are queued at 9:15 AM India time on the first of each month. A fine event is de-duplicated per fine and calendar month. The app does not send a reset email when SMTP is unavailable; the member must contact staff instead.

If a previously shared Gmail password/app password is still active, revoke it and generate a new app password before configuring email. Never send the replacement secret in chat.

The database assigns IDs for new catalog books, authors, vendors, acquisition records, and physical copies. To add a new catalog book, use the staff **Add Book** page and choose an existing section and book type. Enter at least one author, one per line as `First|Last` or `First|Middle|Last`; each line creates an author record associated with that title. Adding a book does not create physical copies. Recording an acquisition is procurement only. Dataset values establish `Purchase_Price` as a per-copy price; total expenditure is quantity multiplied by unit price. On **Acquisitions**, record receipt only after copies physically arrive; partial deliveries are supported and require only the physically received quantity. No shelf number is requested. New copies are assigned accession numbers in the established `ACC<Copy_ID>` style. The legacy database `COPY.Shelf_Number` column is retained for existing schema/data compatibility and is left empty for new receipts.

Members can change their password while signed in using **Update Password**. The login page's **Forgot member password?** link sends a one-time reset link to a valid registered `MEMBER_EMAIL` address; reset email requires migration 12, Gmail SMTP configuration, and `LIBRARY_PUBLIC_BASE_URL` pointing to the site's public base URL. Staff can update a member's username and optionally set a new password from **Members > Login credentials**. The password visibility button is added beside password fields. Due-date reminders are queued one day before the due date. Unpaid-fine reminders are queued monthly on the first day. Reservation availability messages are queued when a copy is held for pickup; all member email delivery requires opt-in, a valid registered address, migrations 07/08, and configured SMTP.

1. Open `src/main/java/edu/iitbhu/library/LibraryApplication.java`.
2. Click the green **Play** icon next to `main` > **Run**.
3. The console should show `Started LibraryApplication`; bootstrap credentials are never printed.
4. Open **http://localhost:8080/login**.

Existing database accounts are preserved. For a fresh install, at least one bootstrap role must be configured before login is possible.

To stop: press the red square in IntelliJ.

### Without IntelliJ (command line)
Install Maven (https://maven.apache.org/download.cgi, install steps: https://maven.apache.org/install.html), open CMD in the project folder, set the database variables from Step 4, then run:

```cmd
mvn clean test
mvn spring-boot:run
```

Keep the database variables set in that same CMD window. The correct Maven goal is `spring-boot:run` (with a hyphen). An error such as `Access denied for user ... (using password: NO)` means MySQL received no password; verify `DB_USERNAME` and `DB_PASSWORD` in that terminal. An error naming `DataSeeder` can simply identify the first startup code that queried MySQL—it does not by itself mean the seeder is the cause.

## Step 6: Demo script (what to show your evaluator)
1. Log in with the configured borrower bootstrap account (or any existing borrower account), then try http://localhost:8080/staff/issue. You get **403**, so the portals are separated.
2. Log out, log in with the configured staff bootstrap account, open **Issue Book**, and enter a valid Member ID and an *Available* Copy ID. The page shows the new Issue ID and the row appears in the table. This is the **INSERT**.
   For a Reference copy, use a Faculty member; its due date is the next calendar day. A nonfaculty member must be rejected.
3. Try issuing the same Copy ID again. The trigger's message appears (*Physical copy is not available*).
4. On **Return Book**, use **Declare Lost** for an issued book. The copy remains `Lost`, the loan is closed, and the member is charged catalog `BOOK.Price` plus 10% of any ₹1/day late fine accrued by the loss date.
5. To demonstrate the three-loss restriction, declare three different physical copies lost for the same member; their titles do not matter. The database trigger rejects new issues for that member for three months from the third loss.
6. Show an overdue return: run `sql/03_demo_backdate.sql` (edit the Issue ID), then **Return Book** that Issue ID. Message: *returned 6 day(s) late. Fine charged: Rs 6.00*. This is the **UPDATE**, and the fine comes from the trigger.
7. Log in as the member who owns that loan and open **My Fines** to view the fine. Members cannot record payments or open payment receipts.
8. **Search Catalog**: find a book with 0 available copies, click **Reserve**, and see the queue position (set by your trigger).
9. Reservation hold check: return an issued copy of that reserved title. The first eligible active reservation gets a `RESERVATION_HOLD` with status `Ready` and a two-day pickup deadline; the app also queues a notification if the member opted in. The catalog shows the held copy as on hold rather than generally available. Try issuing that copy to a different member: the issue trigger rejects it. Try marking the copy `Damaged` or `Lost`: the copy trigger rejects it. Issue the copy to the hold owner: the hold becomes `Collected` and the reservation becomes `Fulfilled`. A member can cancel an active reservation from **My Reservations**.
10. Duplicate/expiry check: in the disposable database only, confirm a second `INSERT` of a `Ready` hold for the same `Copy_ID` or `Reservation_ID` fails on the unique index. A scheduled check runs about once per minute and expires stale holds; it releases the copy and allocates the next queued reservation. To test expiry, set a test hold's `Expires_At` into the past in the disposable schema, wait for the scheduler or trigger the reservation page, then verify the hold is `Expired`, the reservation is `Cancelled`, and the next member receives the hold.
11. Staff-only payment UI check: open **Fines**. The **Record demo payment** button writes a simulation receipt and marks the fine paid in the demo ledger; it does not collect money, create a UPI QR, or verify a provider. Do not use it to record a real payment.

**Payment limitation:** the current code has no Razorpay/provider integration. Adding Razorpay key ID, key secret, webhook secret, or a merchant UPI ID to environment variables will not enable real payments. Do not collect money through this demo workflow.

## Troubleshooting
| Error | Fix |
|---|---|
| `Access denied for user 'root'` | Check `DB_USERNAME` and `DB_PASSWORD` in the app's launch environment |
| `Communications link failure` | MySQL not running, or the port is not 3306 |
| `Unknown database` | Check `DB_URL` and the database name in Workbench. Use the fresh-install schema only for a new disposable database; it drops and recreates its named database. |
| `Table ... doesn't exist` (MEMBER etc.) | Check that `DB_URL` points to the intended prepared schema. Do not rebuild or re-import a populated database. |
| `Port 8080 was already in use` | Set `server.port=8081` in application.properties and use :8081 |
| `invalid source release: 25` | JDK too old. Install JDK 25 and select it in Project Structure |
| Maven dependencies fail to download | Check internet. In IntelliJ use the Maven tab > Reload |
| No bootstrap account is created | Check all three environment variables for that role and confirm its linked staff/member ID exists |
| Page shows "Whitelabel Error Page" | Inspect the local IntelliJ console for the cause; do not share passwords, app passwords, or API keys from logs. |

## File map
| File | Role |
|---|---|
| `LoginController` | login, logout, creates the session |
| `AuthInterceptor`, `WebConfig` | blocks wrong or no role from `/staff/**` and `/student/**` |
| `StaffController` | issue (INSERT), return/renew/lost (UPDATE), hold allocation after return |
| `ReservationService` | reservation queue, ready holds, expiry, cancellation, hold pickup |
| `StudentController` | my books, fines, catalog, reserve (INSERT), reservations |
| `DataSeeder` | creates USER_ACCOUNT and optionally bootstraps configured accounts |
| `src/main/resources/templates/` | the pages (Thymeleaf) |
| `src/main/resources/static/style.css` | styling (staff = blue, member portal = green) |

## Viva questions to prepare
- *Why a session?* HTTP is stateless, so the server stores who is logged in.
- *Where are rules enforced?* In MySQL triggers, so any client gets the same rules.
- *How do you stop SQL injection?* Prepared statements with `?`.
- *Why not store plain passwords?* BCrypt hashes cannot be reversed.
- *Which workflow tables does the application use?* `USER_ACCOUNT` is created at startup; optional migration 07 adds simulated payment, renewal, reservation hold, notification, email outbox, and audit-log tables. Migration 08 adds member email preferences. Migration 09 adds reservation-hold enforcement triggers, replaces `trg_reservation` with a hold-aware version, and adds functional unique indexes that prevent duplicate ready holds and duplicate open loans per copy. Explain that `mvn clean test` uses mocks, the separate live integration suite was run against a disposable schema, and migrations must be reviewed before use on populated data.
