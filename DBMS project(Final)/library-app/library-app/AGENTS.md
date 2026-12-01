# AGENTS.md

## Project
Spring Boot 3.5.16 + Thymeleaf + `JdbcTemplate` + MySQL library management app. Java 25, Maven. There is no JPA/ORM and no lint/formatter/typecheck task; SQL is written inline in controllers/services and business rules live in MySQL triggers.

This working copy is not a Git repository. `.github/modernize/` contains historical upgrade artifacts, not CI.

## Commands (Windows PowerShell)
The default shell `java` is 24 and `mvn` is not on `PATH`. Use the installed JDK 25 and Maven 3.10.0:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\AppData\Local\jdks\jdk-25.0.2(1)"
$env:PATH = "$env:JAVA_HOME\bin;$env:USERPROFILE\.maven\maven-3.10.0\bin;$env:PATH"
mvn test
```

- Full verification: `mvn clean test` (currently 70 mocked tests, 0 failures).
- Live MySQL verification (disposable schema only): `mvn -q -Dtest=MySqlReservationIntegrationIT test` with `MYSQL_IT_URL`, `MYSQL_IT_USERNAME`, and `MYSQL_IT_PASSWORD`; currently 13 tests, 0 failures. The class ends in `IT`, so normal `mvn clean test` does not run it.
- Focused test: `mvn -q -Dtest=StaffIssueWebTest test`
- Single method: `mvn -q -Dtest=StaffIssueWebTest#facultyReferenceLoanUsesNextCalendarDayDueDate test`
- Compile only: `mvn -q -DskipTests compile`
- Run app: `mvn spring-boot:run`; login at `http://localhost:8080/login`
- Never commit passwords or Gmail app passwords. Database credentials come from `DB_USERNAME`/`DB_PASSWORD` (and optional `DB_URL`); mail credentials from `LIBRARY_MAIL_*`. See `SETUP_GUIDE.md` for bootstrap account variables.

## Architecture
- Entrypoint: `src/main/java/edu/iitbhu/library/LibraryApplication.java`. Port 8080.
- Portal split is `/staff/**` vs `/student/**`, enforced by `WebConfig` + `AuthInterceptor`.
- Persisted roles are `staff` and `student`; `student` is the legacy permission name for the borrower portal. Borrower identity is `MEMBER.Member_ID`, not a `STUDENT` row.
- POST requests use a custom CSRF token, not Spring Security. Every POST needs `_csrf`; Thymeleaf forms get it from the `csrfToken` model attribute (`CsrfTokenAdvice`). New POST tests must add `_csrf` plus `sessionAttr("csrfToken", ...)`.
- Controllers: `StaffController` (circulation/dashboard), `StaffInventoryController`, `StaffMembersController`, `StaffProcurementController`, `StudentController`, `StudentNotificationController`, `LoginController`. Templates: `src/main/resources/templates/{staff,student}/`; shared `fragments.html`.

## Database
- Canonical schema: `sqlsource/createschema.sql`; canonical triggers: `sqlsource/createtrigger.sql`. The dataset folder (`Library_Management_Large_Dataset (2)/...`) provides CSVs and `load_csv.py`; the sibling folder with ` copy` in its name is a duplicate—do not edit it.
- `sqlsource/createschema.sql` starts with `DROP DATABASE`. Never run it, reload CSVs, or run destructive scripts against a populated database.
- `sql/` contains additive migrations for existing databases, not a fresh-install schema. Test them on a disposable `Library_Management_System_test` database first; `sql/07_workflow_features_test.sql`, `sql/08_member_email_preferences_test.sql`, and `sql/09_reservation_hold_enforcement_test.sql` are the test-database variants. `sql/04_auto_generated_library_ids.sql` is verification-only. Migration `09` must follow `07` (and normally `08`) and installs the reservation-hold issue, hold-validation, and copy-damage/loss guard triggers, replaces the canonical `trg_reservation` with a hold-aware version, and adds functional unique indexes `uq_hold_ready_copy`, `uq_hold_ready_reservation`, and `uq_open_issue_copy` that prevent duplicate ready holds and duplicate open loans per copy. Generated columns were rejected by MySQL 8.0.46 with error 1215 on this table. Migration 09 is applied to the disposable test database in this working copy, not to the original populated database.
- Business rules are trigger-enforced: issue limits, reference books (faculty-only, next-day due), overdue suspension, ₹1/day fines, lost-book charge, reservation availability/queue. If changing a rule, update `sqlsource/createtrigger.sql` and reinstall triggers rather than duplicating logic only in Java.
- Generated IDs: `BOOK`, `AUTHOR`, `COPY`, `VENDOR`, `ACQUISITION`, `FINE`, `ACQUISITION_RECEIPT`. Manually assigned IDs: `MEMBER`, `LIBRARY_STAFF`, `ISSUE_RECORD`, `RESERVATION`; do not convert them.
- Current fine payments are simulated via `SIMULATED_FINE_PAYMENT` (migration 07). `sql/06_razorpay_fine_payments.sql` is the older `FINE_PAYMENT` path; do not assume either table exists without checking.

## Testing
- Normal tests mock `JdbcTemplate`/services (`@WebMvcTest`, Mockito); they do not connect to MySQL. Passing `mvn test` does not verify SQL, migrations, or live rendering. Reservation/return/renew/lost assertions are in `ReservationServiceTest` and `StaffCirculationWebTest`; member cancellation (including conditional button rendering), hold-aware catalog counts, and context-path redirects are covered by `StudentReservationsWebTest` and `AuthInterceptorTest`. The normal suite is currently 70 tests.
- `MySqlReservationIntegrationIT` is the exception: it requires real MySQL credentials in `MYSQL_IT_*`, refuses any database other than `Library_Management_System_test`, and covers triggers, holds, concurrency, and local SMTP capture. It must never point at the original populated database.
- Tests match SQL by substring (e.g. `contains("FROM MEMBER M")`); changing query text may require updating mocks in the corresponding test.
- `PortalPageRenderingWebTest` renders the main portal pages; add template/route changes to its coverage where practical.
- Manual database/UI checks are documented in `STAFF_DASHBOARD_CHECKLIST.md` and `STAFF_PROCUREMENT_CHECKLIST.md`. `PROJECT_FINALIZATION_STATUS.md` records what is verified vs. not tested; read it before claiming a workflow is complete.
