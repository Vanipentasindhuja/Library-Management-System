USE Library_Management_System;

-- Read-only preflight for the staff book, vendor, acquisition, and receipt forms.
-- Run this before choosing a migration; it never alters data or schema.
SELECT expected.Table_Name, expected.Column_Name,
       CASE
           WHEN actual.COLUMN_NAME IS NULL THEN 'MISSING'
           WHEN expected.Column_Name = CONCAT(expected.Table_Name, '_ID')
                AND expected.Table_Name IN ('BOOK','AUTHOR','COPY','VENDOR','ACQUISITION')
                AND actual.EXTRA NOT LIKE '%auto_increment%' THEN 'PRESENT - NOT AUTO_INCREMENT'
           ELSE 'PRESENT'
       END AS Schema_Status,
       actual.COLUMN_TYPE,
       actual.IS_NULLABLE,
       actual.COLUMN_KEY,
       actual.EXTRA
FROM (
    SELECT 'BOOK' AS Table_Name, 'Book_ID' AS Column_Name
    UNION ALL SELECT 'BOOK', 'Title'
    UNION ALL SELECT 'BOOK', 'Edition'
    UNION ALL SELECT 'BOOK', 'Publisher'
    UNION ALL SELECT 'BOOK', 'Price'
    UNION ALL SELECT 'BOOK', 'Section_ID'
    UNION ALL SELECT 'BOOK', 'Book_Type_ID'
    UNION ALL SELECT 'AUTHOR', 'Author_ID'
    UNION ALL SELECT 'AUTHOR', 'First_Name'
    UNION ALL SELECT 'AUTHOR', 'Middle_Name'
    UNION ALL SELECT 'AUTHOR', 'Last_Name'
    UNION ALL SELECT 'BOOK_AUTHOR', 'Book_ID'
    UNION ALL SELECT 'BOOK_AUTHOR', 'Author_ID'
    UNION ALL SELECT 'VENDOR', 'Vendor_ID'
    UNION ALL SELECT 'VENDOR', 'First_Name'
    UNION ALL SELECT 'VENDOR', 'Middle_Name'
    UNION ALL SELECT 'VENDOR', 'Last_Name'
    UNION ALL SELECT 'VENDOR', 'Street'
    UNION ALL SELECT 'VENDOR', 'City'
    UNION ALL SELECT 'VENDOR', 'State'
    UNION ALL SELECT 'VENDOR', 'PIN_Code'
    UNION ALL SELECT 'ACQUISITION', 'Acquisition_ID'
    UNION ALL SELECT 'ACQUISITION', 'Book_ID'
    UNION ALL SELECT 'ACQUISITION', 'Vendor_ID'
    UNION ALL SELECT 'ACQUISITION', 'Employee_ID'
    UNION ALL SELECT 'ACQUISITION', 'Order_Date'
    UNION ALL SELECT 'ACQUISITION', 'Quantity'
    UNION ALL SELECT 'ACQUISITION', 'Purchase_Price'
    UNION ALL SELECT 'COPY', 'Book_ID'
    UNION ALL SELECT 'COPY', 'Copy_ID'
    UNION ALL SELECT 'COPY', 'Acquisition_ID'
    UNION ALL SELECT 'COPY', 'Accession_Number'
    UNION ALL SELECT 'COPY', 'Shelf_Number'
    UNION ALL SELECT 'COPY', 'Status'
) expected
LEFT JOIN INFORMATION_SCHEMA.COLUMNS actual
    ON actual.TABLE_SCHEMA = DATABASE()
   AND actual.TABLE_NAME = expected.Table_Name
   AND actual.COLUMN_NAME = expected.Column_Name
ORDER BY expected.Table_Name, expected.Column_Name;

SELECT 'ACQUISITION_RECEIPT' AS Table_Name,
       CASE WHEN COUNT(*) = 1 THEN 'PRESENT' ELSE 'MISSING' END AS Schema_Status
FROM INFORMATION_SCHEMA.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'ACQUISITION_RECEIPT';

-- This query must return five rows with EXTRA containing auto_increment.
SELECT TABLE_NAME, COLUMN_NAME, EXTRA,
       CASE WHEN EXTRA LIKE '%auto_increment%' THEN 'PASS' ELSE 'REVIEW' END AS ID_Status
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND (TABLE_NAME, COLUMN_NAME) IN (
      ('BOOK', 'Book_ID'),
      ('AUTHOR', 'Author_ID'),
      ('VENDOR', 'Vendor_ID'),
      ('ACQUISITION', 'Acquisition_ID'),
      ('COPY', 'Copy_ID')
  )
ORDER BY TABLE_NAME;
-- demo--
SELECT 'BOOK' AS Table_Name, COUNT(*) AS Row_Count, MAX(Book_ID) AS Max_ID FROM BOOK
UNION ALL SELECT 'AUTHOR', COUNT(*), MAX(Author_ID) FROM AUTHOR
UNION ALL SELECT 'COPY', COUNT(*), MAX(Copy_ID) FROM COPY
UNION ALL SELECT 'VENDOR', COUNT(*), MAX(Vendor_ID) FROM VENDOR
UNION ALL SELECT 'ACQUISITION', COUNT(*), MAX(Acquisition_ID) FROM ACQUISITION;