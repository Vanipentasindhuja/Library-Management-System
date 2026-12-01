-- Repair only the seven foreign keys accidentally removed from the populated
-- database while running migration 10 in the wrong Workbench schema.
-- Do not run this unless the orphan preflight below returns zero for every row.
-- This does not change application data or generated-ID settings.

SELECT 'acquisition_receipt -> acquisition' AS Relationship, COUNT(*) AS Orphan_Rows
FROM Library_Management_System.acquisition_receipt c
LEFT JOIN Library_Management_System.acquisition p ON p.Acquisition_ID=c.Acquisition_ID
WHERE p.Acquisition_ID IS NULL
UNION ALL
SELECT 'copy -> acquisition', COUNT(*)
FROM Library_Management_System.copy c
LEFT JOIN Library_Management_System.acquisition p ON p.Acquisition_ID=c.Acquisition_ID
WHERE c.Acquisition_ID IS NOT NULL AND p.Acquisition_ID IS NULL
UNION ALL
SELECT 'book_author -> author', COUNT(*)
FROM Library_Management_System.book_author c
LEFT JOIN Library_Management_System.author p ON p.Author_ID=c.Author_ID
WHERE p.Author_ID IS NULL
UNION ALL
SELECT 'acquisition -> book', COUNT(*)
FROM Library_Management_System.acquisition c
LEFT JOIN Library_Management_System.book p ON p.Book_ID=c.Book_ID
WHERE p.Book_ID IS NULL
UNION ALL
SELECT 'book_author -> book', COUNT(*)
FROM Library_Management_System.book_author c
LEFT JOIN Library_Management_System.book p ON p.Book_ID=c.Book_ID
WHERE p.Book_ID IS NULL
UNION ALL
SELECT 'copy -> book', COUNT(*)
FROM Library_Management_System.copy c
LEFT JOIN Library_Management_System.book p ON p.Book_ID=c.Book_ID
WHERE p.Book_ID IS NULL
UNION ALL
SELECT 'reservation -> book', COUNT(*)
FROM Library_Management_System.reservation c
LEFT JOIN Library_Management_System.book p ON p.Book_ID=c.Book_ID
WHERE p.Book_ID IS NULL;

-- Run the following ALTER statements only after confirming all seven orphan
-- counts above are zero. MySQL DDL commits each statement separately.
ALTER TABLE Library_Management_System.acquisition_receipt
    ADD CONSTRAINT acquisition_receipt_ibfk_1
    FOREIGN KEY (Acquisition_ID)
    REFERENCES Library_Management_System.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE Library_Management_System.copy
    ADD CONSTRAINT fk_copy_acquisition
    FOREIGN KEY (Acquisition_ID)
    REFERENCES Library_Management_System.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE Library_Management_System.book_author
    ADD CONSTRAINT book_author_ibfk_2
    FOREIGN KEY (Author_ID)
    REFERENCES Library_Management_System.author (Author_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;

ALTER TABLE Library_Management_System.acquisition
    ADD CONSTRAINT acquisition_ibfk_1
    FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE Library_Management_System.book_author
    ADD CONSTRAINT book_author_ibfk_1
    FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;

ALTER TABLE Library_Management_System.copy
    ADD CONSTRAINT copy_ibfk_1
    FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE Library_Management_System.reservation
    ADD CONSTRAINT reservation_ibfk_2
    FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;

SELECT kcu.TABLE_NAME AS Child_Table,
       kcu.CONSTRAINT_NAME,
       kcu.COLUMN_NAME AS Child_Column,
       kcu.REFERENCED_TABLE_NAME AS Parent_Table,
       kcu.REFERENCED_COLUMN_NAME AS Parent_Column,
       rc.UPDATE_RULE,
       rc.DELETE_RULE
FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE kcu
JOIN INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS rc
  ON rc.CONSTRAINT_SCHEMA=kcu.CONSTRAINT_SCHEMA
 AND rc.CONSTRAINT_NAME=kcu.CONSTRAINT_NAME
 AND rc.TABLE_NAME=kcu.TABLE_NAME
WHERE kcu.CONSTRAINT_SCHEMA='Library_Management_System'
  AND kcu.CONSTRAINT_NAME IN (
      'acquisition_receipt_ibfk_1',
      'fk_copy_acquisition',
      'book_author_ibfk_2',
      'acquisition_ibfk_1',
      'book_author_ibfk_1',
      'copy_ibfk_1',
      'reservation_ibfk_2'
  )
ORDER BY kcu.TABLE_NAME, kcu.CONSTRAINT_NAME;
