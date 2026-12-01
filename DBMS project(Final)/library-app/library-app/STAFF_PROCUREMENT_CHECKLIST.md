# Staff procurement manual verification

The book, acquisition, and vendor routes are staff-only under the existing `/staff/**` interceptor. The canonical schema already defines generated IDs, so `sql/04_auto_generated_library_ids.sql` is a read-only check, not an ALTER migration. For an older database without receipt tracking, back it up and review the additive `sql/05_acquisition_receiving_and_copy_ids.sql` script before applying it. For a fresh install, the canonical schema creates these columns and tables.

## Authorization and navigation

1. Sign in as staff and open `/staff/books`, `/staff/acquisitions`, and `/staff/vendors`.
2. Open a vendor from the acquisitions expenditure table and from the vendor list.
3. Sign out and retry both routes; verify each redirects to login.
4. Sign in as student and retry each route; verify access is forbidden.
5. Confirm Dashboard, Issue Book, Return Book, Add Book, Acquisitions, Vendors, and Logout links resolve, and student navigation remains unchanged.

## Read-only acquisition checks

Use a read-only query against the selected database and compare results to the pages:

```sql
SELECT AC.Acquisition_ID, AC.Order_Date, B.Title, V.Vendor_ID,
       V.First_Name, V.Last_Name, S.Employee_ID, AC.Quantity,
       AC.Purchase_Price AS Unit_Purchase_Price,
       AC.Purchase_Price*AC.Quantity AS Total_Purchase_Price
FROM ACQUISITION AC
JOIN BOOK B ON B.Book_ID=AC.Book_ID
JOIN VENDOR V ON V.Vendor_ID=AC.Vendor_ID
JOIN LIBRARY_STAFF S ON S.Employee_ID=AC.Employee_ID
ORDER BY AC.Order_Date DESC, AC.Acquisition_ID DESC;

SELECT V.Vendor_ID, V.First_Name, V.Last_Name,
       COUNT(AC.Acquisition_ID) AS Acquisition_Count,
       COALESCE(SUM(AC.Quantity),0) AS Quantity_Ordered,
       COALESCE(SUM(AC.Purchase_Price*AC.Quantity),0) AS Recorded_Expenditure
FROM VENDOR V LEFT JOIN ACQUISITION AC ON AC.Vendor_ID=V.Vendor_ID
GROUP BY V.Vendor_ID, V.First_Name, V.Last_Name;
```

Apply acquisition ID, vendor, title, and date filters and compare displayed rows. Date filters use inclusive start and end dates. The requirements name `Purchase_Price` but do not define its unit. The established CSV values indicate a per-copy price: across all 161 rows, `Purchase_Price / BOOK.Price` ranges from about 0.55 to 0.85, while dividing by quantity produces implausibly low 0.07 to 0.42 ratios. Treat `Purchase_Price` as a unit price and calculate expenditure as `SUM(Purchase_Price * Quantity)`; do not rewrite stored historical values.

## Create/update checks

Use a test database. Do not run destructive schema scripts or alter historical data as a test.

1. Add a catalog book using existing section and book type rows and at least one author line. Verify MySQL generated its `BOOK_ID`, linked generated author IDs through `BOOK_AUTHOR`, and created no `COPY` rows.
2. Add a vendor and optional contacts. Verify MySQL generated its `VENDOR_ID` and the contact rows reference that ID.
3. Record an acquisition for an existing book/vendor while signed in as staff. The logged-in staff record is used as the employee ID. Verify MySQL generated its `Acquisition_ID` and stored the entered date, quantity, and total price. Confirm that this does not create copies.
4. Confirm a partial physical delivery by entering only its received quantity. Verify the receipt event, generated `COPY.Copy_ID`, `ACC<Copy_ID>` accession number, `Available` status, book link, and acquisition link. Verify the outstanding quantity decreased by the received amount.
5. Record a later partial delivery and confirm the remaining quantity reaches zero. Try to receive more than the outstanding amount; verify the transaction is rejected without adding receipt or copy rows. Confirm a retry after a successful receipt cannot exceed the ordered quantity. Try a future order date and a nonpositive received quantity; each must be rejected.
6. Verify unit purchase price matches stored `Purchase_Price`, line total equals `Purchase_Price * Quantity`, and quantity remains a separate count.
7. Verify invalid catalog fields/references, nonpositive quantity, and negative/overprecision amounts show errors and do not create records.
8. Update vendor information and add a new contact. Verify acquisition rows remain unchanged and pre-existing contact rows are preserved.
9. Filter expenditure by date range and vendor, then compare with `SUM(Purchase_Price * Quantity)` for that vendor and period; verify the combined vendor/date filter works.
10. In a disposable database, declare an issued copy lost once before its due date and once after it. Verify the copy remains `Lost`, the issue closes, and the fine is respectively `BOOK.Price` or `BOOK.Price + (Days_Late * 1.00 * 0.10)`.

The receipt migration creates a receipt ledger and nullable acquisition reference on `COPY`. Do not backfill receipts for historical acquisitions unless arrival is independently verified. The application does not claim that an order is received merely because it was recorded.

Verify receipt history and copy provenance separately:

```sql
SELECT AR.Receipt_ID, AR.Acquisition_ID, AR.Employee_ID,
       AR.Quantity_Received, AR.Received_At
FROM ACQUISITION_RECEIPT AR
ORDER BY AR.Receipt_ID;

SELECT Copy_ID, Book_ID, Acquisition_ID, Accession_Number, Status
FROM COPY
WHERE Acquisition_ID IS NOT NULL
ORDER BY Acquisition_ID, Copy_ID;
```

## Automated tests

Run from the project root:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\AppData\Local\jdks\jdk-25.0.2(1)"
$env:PATH = "$env:JAVA_HOME\bin;$env:USERPROFILE\.maven\maven-3.10.0\bin;$env:PATH"
mvn test
```

Automated tests cover controller empty results/validation, staff-vs-student route authorization (including copy receipt POST), acquisition filtering SQL shape, and MVC rendering of acquisition/vendor pages and the receipt form. They mock database responses; SQL behavior and CRUD results still require the manual checks above against MySQL.
