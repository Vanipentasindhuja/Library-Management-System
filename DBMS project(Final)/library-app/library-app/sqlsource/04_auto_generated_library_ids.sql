USE Library_Management_System;

-- The canonical schema already declares these primary keys AUTO_INCREMENT.
-- Do not ALTER populated keys: the FKs and CSV-assigned historical IDs must remain intact.
-- This read-only check replaces the failed migration that attempted redundant ALTERs.
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, EXTRA,
       CASE
           WHEN EXTRA LIKE '%auto_increment%' THEN 'PASS'
           ELSE 'REVIEW: generated-ID policy is not present in this database'
       END AS Verification_Status
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND (TABLE_NAME, COLUMN_NAME) IN (
      ('BOOK', 'Book_ID'),
      ('AUTHOR', 'Author_ID'),
      ('COPY', 'Copy_ID'),
      ('VENDOR', 'Vendor_ID'),
      ('ACQUISITION', 'Acquisition_ID')
  )
ORDER BY TABLE_NAME;
