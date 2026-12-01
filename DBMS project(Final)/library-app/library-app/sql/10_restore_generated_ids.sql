-- Production repair for the observed Library_Management_System schema.
-- BACK UP THE DATABASE FIRST. Test the equivalent test migration and all
-- procurement forms before running this file. MySQL DDL commits per statement.
-- Every DDL statement is schema-qualified to prevent a Workbench active-schema
-- mistake from targeting another database.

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
WHERE p.Book_ID IS NULL
UNION ALL
SELECT 'issue_record -> copy', COUNT(*)
FROM Library_Management_System.issue_record c
LEFT JOIN Library_Management_System.copy p ON p.Copy_ID=c.Copy_ID
WHERE p.Copy_ID IS NULL
UNION ALL
SELECT 'reservation_hold -> copy', COUNT(*)
FROM Library_Management_System.reservation_hold c
LEFT JOIN Library_Management_System.copy p ON p.Copy_ID=c.Copy_ID
WHERE p.Copy_ID IS NULL
UNION ALL
SELECT 'acquisition -> vendor', COUNT(*)
FROM Library_Management_System.acquisition c
LEFT JOIN Library_Management_System.vendor p ON p.Vendor_ID=c.Vendor_ID
WHERE p.Vendor_ID IS NULL
UNION ALL
SELECT 'vendor_email -> vendor', COUNT(*)
FROM Library_Management_System.vendor_email c
LEFT JOIN Library_Management_System.vendor p ON p.Vendor_ID=c.Vendor_ID
WHERE p.Vendor_ID IS NULL
UNION ALL
SELECT 'vendor_phone -> vendor', COUNT(*)
FROM Library_Management_System.vendor_phone c
LEFT JOIN Library_Management_System.vendor p ON p.Vendor_ID=c.Vendor_ID
WHERE p.Vendor_ID IS NULL;

SELECT 'BOOK' AS Table_Name, COUNT(*) AS Row_Count, MAX(Book_ID) AS Max_ID FROM Library_Management_System.book
UNION ALL SELECT 'AUTHOR', COUNT(*), MAX(Author_ID) FROM Library_Management_System.author
UNION ALL SELECT 'COPY', COUNT(*), MAX(Copy_ID) FROM Library_Management_System.copy
UNION ALL SELECT 'VENDOR', COUNT(*), MAX(Vendor_ID) FROM Library_Management_System.vendor
UNION ALL SELECT 'ACQUISITION', COUNT(*), MAX(Acquisition_ID) FROM Library_Management_System.acquisition;

-- Continue only if all twelve orphan counts above are zero.
ALTER TABLE Library_Management_System.acquisition_receipt DROP FOREIGN KEY acquisition_receipt_ibfk_1;
ALTER TABLE Library_Management_System.copy DROP FOREIGN KEY fk_copy_acquisition;
ALTER TABLE Library_Management_System.book_author DROP FOREIGN KEY book_author_ibfk_2;
ALTER TABLE Library_Management_System.acquisition DROP FOREIGN KEY acquisition_ibfk_1;
ALTER TABLE Library_Management_System.book_author DROP FOREIGN KEY book_author_ibfk_1;
ALTER TABLE Library_Management_System.copy DROP FOREIGN KEY copy_ibfk_1;
ALTER TABLE Library_Management_System.reservation DROP FOREIGN KEY reservation_ibfk_2;
ALTER TABLE Library_Management_System.issue_record DROP FOREIGN KEY issue_record_ibfk_2;
ALTER TABLE Library_Management_System.reservation_hold DROP FOREIGN KEY fk_reservation_hold_copy;
ALTER TABLE Library_Management_System.acquisition DROP FOREIGN KEY acquisition_ibfk_2;
ALTER TABLE Library_Management_System.vendor_email DROP FOREIGN KEY vendor_email_ibfk_1;
ALTER TABLE Library_Management_System.vendor_phone DROP FOREIGN KEY vendor_phone_ibfk_1;

ALTER TABLE Library_Management_System.book
    MODIFY COLUMN Book_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System.author
    MODIFY COLUMN Author_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System.copy
    MODIFY COLUMN Copy_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System.vendor
    MODIFY COLUMN Vendor_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System.acquisition
    MODIFY COLUMN Acquisition_ID INT NOT NULL AUTO_INCREMENT;

ALTER TABLE Library_Management_System.acquisition_receipt
    ADD CONSTRAINT acquisition_receipt_ibfk_1 FOREIGN KEY (Acquisition_ID)
    REFERENCES Library_Management_System.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.copy
    ADD CONSTRAINT fk_copy_acquisition FOREIGN KEY (Acquisition_ID)
    REFERENCES Library_Management_System.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.book_author
    ADD CONSTRAINT book_author_ibfk_2 FOREIGN KEY (Author_ID)
    REFERENCES Library_Management_System.author (Author_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System.acquisition
    ADD CONSTRAINT acquisition_ibfk_1 FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.book_author
    ADD CONSTRAINT book_author_ibfk_1 FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System.copy
    ADD CONSTRAINT copy_ibfk_1 FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.reservation
    ADD CONSTRAINT reservation_ibfk_2 FOREIGN KEY (Book_ID)
    REFERENCES Library_Management_System.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.issue_record
    ADD CONSTRAINT issue_record_ibfk_2 FOREIGN KEY (Copy_ID)
    REFERENCES Library_Management_System.copy (Copy_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.reservation_hold
    ADD CONSTRAINT fk_reservation_hold_copy FOREIGN KEY (Copy_ID)
    REFERENCES Library_Management_System.copy (Copy_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.acquisition
    ADD CONSTRAINT acquisition_ibfk_2 FOREIGN KEY (Vendor_ID)
    REFERENCES Library_Management_System.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System.vendor_email
    ADD CONSTRAINT vendor_email_ibfk_1 FOREIGN KEY (Vendor_ID)
    REFERENCES Library_Management_System.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System.vendor_phone
    ADD CONSTRAINT vendor_phone_ibfk_1 FOREIGN KEY (Vendor_ID)
    REFERENCES Library_Management_System.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;

SELECT TABLE_SCHEMA, TABLE_NAME, COLUMN_NAME, EXTRA,
       CASE WHEN EXTRA LIKE '%auto_increment%' THEN 'PASS' ELSE 'REVIEW' END AS ID_Status
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA='Library_Management_System'
  AND (TABLE_NAME, COLUMN_NAME) IN (
      ('book','Book_ID'), ('author','Author_ID'), ('copy','Copy_ID'),
      ('vendor','Vendor_ID'), ('acquisition','Acquisition_ID')
  )
ORDER BY TABLE_NAME;

SELECT 'BOOK' AS Table_Name, COUNT(*) AS Row_Count, MAX(Book_ID) AS Max_ID FROM Library_Management_System.book
UNION ALL SELECT 'AUTHOR', COUNT(*), MAX(Author_ID) FROM Library_Management_System.author
UNION ALL SELECT 'COPY', COUNT(*), MAX(Copy_ID) FROM Library_Management_System.copy
UNION ALL SELECT 'VENDOR', COUNT(*), MAX(Vendor_ID) FROM Library_Management_System.vendor
UNION ALL SELECT 'ACQUISITION', COUNT(*), MAX(Acquisition_ID) FROM Library_Management_System.acquisition;

SELECT kcu.TABLE_NAME AS Child_Table, kcu.CONSTRAINT_NAME, kcu.COLUMN_NAME AS Child_Column,
       kcu.REFERENCED_TABLE_NAME AS Parent_Table, kcu.REFERENCED_COLUMN_NAME AS Parent_Column,
       rc.UPDATE_RULE, rc.DELETE_RULE
FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE kcu
JOIN INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS rc
  ON rc.CONSTRAINT_SCHEMA=kcu.CONSTRAINT_SCHEMA
 AND rc.CONSTRAINT_NAME=kcu.CONSTRAINT_NAME
 AND rc.TABLE_NAME=kcu.TABLE_NAME
WHERE kcu.CONSTRAINT_SCHEMA='Library_Management_System'
  AND kcu.CONSTRAINT_NAME IN (
      'acquisition_receipt_ibfk_1','fk_copy_acquisition','book_author_ibfk_2',
      'acquisition_ibfk_1','book_author_ibfk_1','copy_ibfk_1','reservation_ibfk_2',
      'issue_record_ibfk_2','fk_reservation_hold_copy','acquisition_ibfk_2',
      'vendor_email_ibfk_1','vendor_phone_ibfk_1'
  )
ORDER BY kcu.TABLE_NAME, kcu.CONSTRAINT_NAME;
