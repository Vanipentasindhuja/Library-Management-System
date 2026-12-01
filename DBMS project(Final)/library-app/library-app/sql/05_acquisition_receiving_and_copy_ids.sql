USE Library_Management_System;

-- Safe, additive upgrade for an older populated database. The canonical schema
-- already includes these receipt objects; this script never changes or renumbers IDs.
SET @has_copy_acquisition_id = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'COPY'
      AND COLUMN_NAME = 'Acquisition_ID'
);
SET @copy_acquisition_column_sql = IF(
    @has_copy_acquisition_id = 0,
    'ALTER TABLE COPY ADD COLUMN Acquisition_ID INT NULL AFTER Book_ID',
    'SELECT 1'
);
PREPARE copy_acquisition_column_stmt FROM @copy_acquisition_column_sql;
EXECUTE copy_acquisition_column_stmt;
DEALLOCATE PREPARE copy_acquisition_column_stmt;

CREATE TABLE IF NOT EXISTS ACQUISITION_RECEIPT (
    Receipt_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Acquisition_ID INT NOT NULL,
    Employee_ID INT NOT NULL,
    Quantity_Received INT NOT NULL,
    Received_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (Quantity_Received > 0),
    FOREIGN KEY (Acquisition_ID) REFERENCES ACQUISITION(Acquisition_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    FOREIGN KEY (Employee_ID) REFERENCES LIBRARY_STAFF(Employee_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB;

SET @has_copy_acquisition_fk = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'COPY'
      AND COLUMN_NAME = 'Acquisition_ID'
      AND REFERENCED_TABLE_NAME = 'ACQUISITION'
);
SET @copy_acquisition_fk_sql = IF(
    @has_copy_acquisition_fk = 0,
    'ALTER TABLE COPY ADD CONSTRAINT fk_copy_acquisition FOREIGN KEY (Acquisition_ID) REFERENCES ACQUISITION(Acquisition_ID) ON UPDATE CASCADE ON DELETE RESTRICT',
    'SELECT 1'
);
PREPARE copy_acquisition_fk_stmt FROM @copy_acquisition_fk_sql;
EXECUTE copy_acquisition_fk_stmt;
DEALLOCATE PREPARE copy_acquisition_fk_stmt;

-- Verify the canonical generated-ID policy and receipt objects without changing them.
SELECT TABLE_NAME, COLUMN_NAME, EXTRA,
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

SELECT TABLE_NAME
FROM INFORMATION_SCHEMA.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'ACQUISITION_RECEIPT';
