# Staff dashboard manual verification

The dashboard is available at `/staff/dashboard` and is protected by the existing `/staff/**` authentication interceptor.

## Access and rendering

1. Start the application with a configured MySQL database and sign in as a staff account.
2. Open `http://localhost:8080/staff/dashboard`; verify the page renders metric cards, activity table or its empty state, and shared staff navigation.
3. Open the dashboard in a private browser window or after logout; verify it redirects to `/login`.
4. Sign in as a borrower account (including a faculty/non-student member account) and open `/staff/dashboard`; verify the request is forbidden.
5. From the staff dashboard navigation, open Dashboard, Issue Book, Return Book, and Logout. Verify the member portal uses member-oriented labels and links to `/student/books`, `/student/catalog`, `/student/reservations`, `/student/fines`, and `/student/notifications`.

## Data and empty-state checks

With the application's selected MySQL database, run these read-only checks:

```sql
SELECT COUNT(*) AS Total_Book_Titles FROM BOOK;
SELECT Status, COUNT(*) AS Copies FROM COPY GROUP BY Status;
SELECT COUNT(*) AS Active_Loans FROM ISSUE_RECORD WHERE Return_Date IS NULL;
SELECT COUNT(*) AS Overdue_Loans
FROM ISSUE_RECORD WHERE Return_Date IS NULL AND Due_Date < CURDATE();
SELECT COUNT(*) AS Active_Reservations
FROM RESERVATION WHERE Reservation_Status='Active';
SELECT Payment_Status, COUNT(*) AS Fine_Count, COALESCE(SUM(Fine_Amount), 0) AS Fine_Total
FROM FINE GROUP BY Payment_Status;
SELECT COUNT(*) AS Acquisitions FROM ACQUISITION;
```

Compare totals with the dashboard. When `sql/07_workflow_features.sql` has been applied, also verify:

```sql
SELECT COUNT(*) AS Damaged_Copies FROM COPY WHERE Status='Damaged';
SELECT COUNT(DISTINCT H.Reservation_ID) AS Awaiting_Collection
FROM RESERVATION_HOLD H
JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID
WHERE H.Hold_Status='Ready'
  AND H.Expires_At>CURRENT_TIMESTAMP
  AND R.Reservation_Status='Active';
SELECT COUNT(*) AS Recorded_Payment_Count,
       COALESCE(SUM(Amount),0) AS Recorded_Payment_Amount
FROM SIMULATED_FINE_PAYMENT;
```

The page omits damage, hold, and simulated-payment metrics if the corresponding tables/check constraint are not installed; it does not display placeholder notes or invent zeroes. The paid-fine count is from `FINE`, while recorded payment totals are from `SIMULATED_FINE_PAYMENT`.

For empty-table handling, use a disposable test database or empty test fixtures. Do not clear or alter the existing library database. Verify zero counts and empty activity message when the relevant tables contain no rows.

## Activity coverage

Verify the activity table includes a recent issue from `ISSUE_RECORD.Issue_Date`, a closed issue from `ISSUE_RECORD.Return_Date`, and an acquisition from `ACQUISITION.Order_Date`; all are sorted newest first and limited to 15 records. Existing database data may not contain each activity type, so absence can be a valid data-dependent result.

## Build and tests

From the project root, run:

```powershell
mvn -DskipTests compile
mvn test
```

Dashboard rendering has mocked MVC coverage. SQL compatibility, actual dashboard totals, and end-to-end rendering still require a backup/disposable database check; successful compilation or mocked tests alone do not verify them.
