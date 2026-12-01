-- This version is tailored to the foreign keys reported from the disposable
-- test schema. Back up that schema before running: MySQL DDL auto-commits.
-- It preserves existing ID values, rows, foreign-key names, and FK actions.
-- All table references are schema-qualified so executing a selected statement
-- cannot accidentally target the populated database.

SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY, EXTRA
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA='Library_Management_System_test'
  AND (TABLE_NAME, COLUMN_NAME) IN (
      ('book','Book_ID'),
      ('author','Author_ID'),
      ('copy','Copy_ID'),
      ('vendor','Vendor_ID'),
      ('acquisition','Acquisition_ID')
  )
ORDER BY TABLE_NAME;

SELECT 'BOOK' AS Table_Name, COUNT(*) AS Row_Count, MAX(Book_ID) AS Max_ID FROM Library_Management_System_test.book
UNION ALL SELECT 'AUTHOR', COUNT(*), MAX(Author_ID) FROM Library_Management_System_test.author
UNION ALL SELECT 'COPY', COUNT(*), MAX(Copy_ID) FROM Library_Management_System_test.copy
UNION ALL SELECT 'VENDOR', COUNT(*), MAX(Vendor_ID) FROM Library_Management_System_test.vendor
UNION ALL SELECT 'ACQUISITION', COUNT(*), MAX(Acquisition_ID) FROM Library_Management_System_test.acquisition;

ALTER TABLE Library_Management_System_test.acquisition_receipt DROP FOREIGN KEY acquisition_receipt_ibfk_1;
ALTER TABLE Library_Management_System_test.copy DROP FOREIGN KEY fk_copy_acquisition;
ALTER TABLE Library_Management_System_test.book_author DROP FOREIGN KEY book_author_ibfk_2;
ALTER TABLE Library_Management_System_test.acquisition DROP FOREIGN KEY acquisition_ibfk_1;
ALTER TABLE Library_Management_System_test.book_author DROP FOREIGN KEY book_author_ibfk_1;
ALTER TABLE Library_Management_System_test.copy DROP FOREIGN KEY copy_ibfk_1;
ALTER TABLE Library_Management_System_test.reservation DROP FOREIGN KEY reservation_ibfk_2;
ALTER TABLE Library_Management_System_test.issue_record DROP FOREIGN KEY issue_record_ibfk_2;
ALTER TABLE Library_Management_System_test.reservation_hold DROP FOREIGN KEY fk_reservation_hold_copy;
ALTER TABLE Library_Management_System_test.acquisition DROP FOREIGN KEY acquisition_ibfk_2;
ALTER TABLE Library_Management_System_test.vendor_email DROP FOREIGN KEY vendor_email_ibfk_1;
ALTER TABLE Library_Management_System_test.vendor_phone DROP FOREIGN KEY vendor_phone_ibfk_1;

SET @probe_fk_exists = (
    SELECT COUNT(*) FROM INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA='Library_Management_System_test'
      AND TABLE_NAME='_fk_gen_probe2' AND CONSTRAINT_NAME='fk_probe2'
);
SET @probe_fk_drop = IF(
    @probe_fk_exists > 0,
    'ALTER TABLE Library_Management_System_test._fk_gen_probe2 DROP FOREIGN KEY fk_probe2',
    'SELECT 1'
);
PREPARE probe_fk_drop_stmt FROM @probe_fk_drop;
EXECUTE probe_fk_drop_stmt;
DEALLOCATE PREPARE probe_fk_drop_stmt;

ALTER TABLE Library_Management_System_test.book
    MODIFY COLUMN Book_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System_test.author
    MODIFY COLUMN Author_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System_test.copy
    MODIFY COLUMN Copy_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System_test.vendor
    MODIFY COLUMN Vendor_ID INT NOT NULL AUTO_INCREMENT;
ALTER TABLE Library_Management_System_test.acquisition
    MODIFY COLUMN Acquisition_ID INT NOT NULL AUTO_INCREMENT;

ALTER TABLE Library_Management_System_test.acquisition_receipt
    ADD CONSTRAINT acquisition_receipt_ibfk_1
    FOREIGN KEY (Acquisition_ID) REFERENCES Library_Management_System_test.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.copy
    ADD CONSTRAINT fk_copy_acquisition
    FOREIGN KEY (Acquisition_ID) REFERENCES Library_Management_System_test.acquisition (Acquisition_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.book_author
    ADD CONSTRAINT book_author_ibfk_2
    FOREIGN KEY (Author_ID) REFERENCES Library_Management_System_test.author (Author_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System_test.acquisition
    ADD CONSTRAINT acquisition_ibfk_1
    FOREIGN KEY (Book_ID) REFERENCES Library_Management_System_test.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.book_author
    ADD CONSTRAINT book_author_ibfk_1
    FOREIGN KEY (Book_ID) REFERENCES Library_Management_System_test.book (Book_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System_test.copy
    ADD CONSTRAINT copy_ibfk_1
    FOREIGN KEY (Book_ID) REFERENCES Library_Management_System_test.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.reservation
    ADD CONSTRAINT reservation_ibfk_2
    FOREIGN KEY (Book_ID) REFERENCES Library_Management_System_test.book (Book_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.issue_record
    ADD CONSTRAINT issue_record_ibfk_2
    FOREIGN KEY (Copy_ID) REFERENCES Library_Management_System_test.copy (Copy_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.reservation_hold
    ADD CONSTRAINT fk_reservation_hold_copy
    FOREIGN KEY (Copy_ID) REFERENCES Library_Management_System_test.copy (Copy_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.acquisition
    ADD CONSTRAINT acquisition_ibfk_2
    FOREIGN KEY (Vendor_ID) REFERENCES Library_Management_System_test.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE RESTRICT;
ALTER TABLE Library_Management_System_test.vendor_email
    ADD CONSTRAINT vendor_email_ibfk_1
    FOREIGN KEY (Vendor_ID) REFERENCES Library_Management_System_test.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;
ALTER TABLE Library_Management_System_test.vendor_phone
    ADD CONSTRAINT vendor_phone_ibfk_1
    FOREIGN KEY (Vendor_ID) REFERENCES Library_Management_System_test.vendor (Vendor_ID)
    ON UPDATE CASCADE ON DELETE CASCADE;

SET @probe_fk_add = IF(
    @probe_fk_exists > 0,
    'ALTER TABLE Library_Management_System_test._fk_gen_probe2 ADD CONSTRAINT fk_probe2 FOREIGN KEY (copy_id) REFERENCES Library_Management_System_test.copy (Copy_ID) ON UPDATE CASCADE ON DELETE RESTRICT',
    'SELECT 1'
);
PREPARE probe_fk_add_stmt FROM @probe_fk_add;
EXECUTE probe_fk_add_stmt;
DEALLOCATE PREPARE probe_fk_add_stmt;

SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY, EXTRA,
       CASE WHEN EXTRA LIKE '%auto_increment%' THEN 'PASS' ELSE 'REVIEW' END AS ID_Status
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA='Library_Management_System_test'
  AND (TABLE_NAME, COLUMN_NAME) IN (
      ('book','Book_ID'),
      ('author','Author_ID'),
      ('copy','Copy_ID'),
      ('vendor','Vendor_ID'),
      ('acquisition','Acquisition_ID')
  )
ORDER BY TABLE_NAME;

SELECT 'BOOK' AS Table_Name, COUNT(*) AS Row_Count, MAX(Book_ID) AS Max_ID FROM Library_Management_System_test.book
UNION ALL SELECT 'AUTHOR', COUNT(*), MAX(Author_ID) FROM Library_Management_System_test.author
UNION ALL SELECT 'COPY', COUNT(*), MAX(Copy_ID) FROM Library_Management_System_test.copy
UNION ALL SELECT 'VENDOR', COUNT(*), MAX(Vendor_ID) FROM Library_Management_System_test.vendor
UNION ALL SELECT 'ACQUISITION', COUNT(*), MAX(Acquisition_ID) FROM Library_Management_System_test.acquisition;
