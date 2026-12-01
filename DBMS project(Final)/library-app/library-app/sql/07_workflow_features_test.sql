
USE Library_Management_System_test;

-- =========================================================
-- 1. SIMULATED FINE PAYMENT
-- =========================================================

CREATE TABLE IF NOT EXISTS SIMULATED_FINE_PAYMENT (
    Payment_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Fine_ID INT NOT NULL UNIQUE,
    Member_ID INT NOT NULL,
    Receipt_Number VARCHAR(40) NULL UNIQUE,
    Amount DECIMAL(10,2) NOT NULL,
    Currency CHAR(3) NOT NULL DEFAULT 'INR',
    Paid_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_simulated_payment_amount
        CHECK (Amount > 0),

    CONSTRAINT chk_simulated_payment_currency
        CHECK (Currency = 'INR'),

    CONSTRAINT fk_simulated_payment_fine
        FOREIGN KEY (Fine_ID)
        REFERENCES FINE(Fine_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    CONSTRAINT fk_simulated_payment_member
        FOREIGN KEY (Member_ID)
        REFERENCES MEMBER(Member_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    INDEX idx_simulated_payment_member_date
        (Member_ID, Paid_At)
) ENGINE=InnoDB;


-- =========================================================
-- 2. ISSUE RENEWAL
-- =========================================================

CREATE TABLE IF NOT EXISTS ISSUE_RENEWAL (
    Renewal_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Issue_ID INT NOT NULL UNIQUE,
    Employee_ID INT NOT NULL,
    Previous_Due_Date DATE NOT NULL,
    New_Due_Date DATE NOT NULL,
    Renewed_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_renewal_dates
        CHECK (New_Due_Date > Previous_Due_Date),

    CONSTRAINT fk_renewal_issue
        FOREIGN KEY (Issue_ID)
        REFERENCES ISSUE_RECORD(Issue_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    CONSTRAINT fk_renewal_employee
        FOREIGN KEY (Employee_ID)
        REFERENCES LIBRARY_STAFF(Employee_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    INDEX idx_renewal_employee_date
        (Employee_ID, Renewed_At)
) ENGINE=InnoDB;


-- =========================================================
-- 3. RESERVATION HOLD
-- =========================================================

CREATE TABLE IF NOT EXISTS RESERVATION_HOLD (
    Hold_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Reservation_ID INT NOT NULL,
    Copy_ID INT NOT NULL,
    Hold_Status VARCHAR(20) NOT NULL DEFAULT 'Ready',
    Ready_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    Expires_At TIMESTAMP NOT NULL,
    Collected_At TIMESTAMP NULL,

    CONSTRAINT chk_reservation_hold_status
        CHECK (
            Hold_Status IN (
                'Ready', 'Collected', 'Expired', 'Cancelled'
            )
        ),

    CONSTRAINT chk_reservation_hold_dates
        CHECK (Expires_At > Ready_At),

    CONSTRAINT fk_reservation_hold_reservation
        FOREIGN KEY (Reservation_ID)
        REFERENCES RESERVATION(Reservation_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    CONSTRAINT fk_reservation_hold_copy
        FOREIGN KEY (Copy_ID)
        REFERENCES COPY(Copy_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    INDEX idx_hold_expiry_status
        (Hold_Status, Expires_At),

    INDEX idx_hold_copy_status
        (Copy_ID, Hold_Status),

    INDEX idx_hold_reservation_status
        (Reservation_ID, Hold_Status)
) ENGINE=InnoDB;


-- =========================================================
-- 4. LIBRARY AUDIT LOG
-- =========================================================

CREATE TABLE IF NOT EXISTS LIBRARY_AUDIT_LOG (
    Audit_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Actor_Username VARCHAR(50) NOT NULL,
    Actor_Role VARCHAR(10) NOT NULL,
    Action_Type VARCHAR(40) NOT NULL,
    Entity_Type VARCHAR(40) NOT NULL,
    Entity_ID VARCHAR(80) NOT NULL,
    Details VARCHAR(1000) NOT NULL,
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_audit_actor_role
        CHECK (Actor_Role IN ('staff', 'student')),

    INDEX idx_audit_entity_date
        (Entity_Type, Entity_ID, Created_At),

    INDEX idx_audit_actor_date
        (Actor_Username, Created_At)
) ENGINE=InnoDB;


-- =========================================================
-- 5. LIBRARY NOTIFICATIONS
-- =========================================================

CREATE TABLE IF NOT EXISTS LIBRARY_NOTIFICATION (
    Notification_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Member_ID INT NOT NULL,
    Event_Key VARCHAR(160) NOT NULL UNIQUE,
    Notification_Type VARCHAR(40) NOT NULL,
    Subject VARCHAR(200) NOT NULL,
    Message VARCHAR(1000) NOT NULL,
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    Read_At TIMESTAMP NULL,

    CONSTRAINT fk_library_notification_member
        FOREIGN KEY (Member_ID)
        REFERENCES MEMBER(Member_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    INDEX idx_notification_member_date
        (Member_ID, Created_At)
) ENGINE=InnoDB;


-- =========================================================
-- 6. EMAIL OUTBOX
-- =========================================================

CREATE TABLE IF NOT EXISTS EMAIL_OUTBOX (
    Email_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Member_ID INT NOT NULL,
    Event_Key VARCHAR(160) NOT NULL UNIQUE,
    Recipient VARCHAR(150) NOT NULL,
    Subject VARCHAR(200) NOT NULL,
    Message VARCHAR(4000) NOT NULL,
    Delivery_Status VARCHAR(20) NOT NULL DEFAULT 'Pending',
    Attempts INT NOT NULL DEFAULT 0,
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    Sent_At TIMESTAMP NULL,
    Last_Error VARCHAR(1000) NULL,

    CONSTRAINT chk_email_delivery_status
        CHECK (Delivery_Status IN ('Pending', 'Sent', 'Failed')),

    CONSTRAINT chk_email_attempts
        CHECK (Attempts >= 0),

    CONSTRAINT fk_email_outbox_member
        FOREIGN KEY (Member_ID)
        REFERENCES MEMBER(Member_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,

    INDEX idx_email_delivery
        (Delivery_Status, Created_At)
) ENGINE=InnoDB;


-- =========================================================
-- 7. UPDATE COPY STATUS CHECK CONSTRAINT
-- =========================================================

SET @copy_status_check = (
    SELECT CONSTRAINT_NAME
    FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'COPY'
      AND CONSTRAINT_TYPE = 'CHECK'
      AND CONSTRAINT_NAME = 'chk_copy_status'
    LIMIT 1
);

SET @drop_copy_status_check = IF(
    @copy_status_check IS NOT NULL,
    'ALTER TABLE `COPY` DROP CHECK `chk_copy_status`',
    'SELECT 1'
);

PREPARE drop_copy_status_check_stmt
FROM @drop_copy_status_check;

EXECUTE drop_copy_status_check_stmt;

DEALLOCATE PREPARE drop_copy_status_check_stmt;

ALTER TABLE `COPY`
    ADD CONSTRAINT chk_copy_status
    CHECK (
        Status IN ('Available', 'Issued', 'Lost', 'Damaged')
    );


-- =========================================================
-- 8. PRESERVE MEMBER FOREIGN-KEY INDEX
--    BEFORE DROPPING THE OLD COMPOSITE UNIQUE INDEX
-- =========================================================

SET @has_member_fk_index = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'RESERVATION'
      AND INDEX_NAME = 'idx_reservation_member_fk'
);

SET @add_member_fk_index = IF(
    @has_member_fk_index = 0,
    'CREATE INDEX `idx_reservation_member_fk` ON `RESERVATION` (`Member_ID`)',
    'SELECT 1'
);

PREPARE add_member_fk_index_stmt
FROM @add_member_fk_index;

EXECUTE add_member_fk_index_stmt;

DEALLOCATE PREPARE add_member_fk_index_stmt;


-- =========================================================
-- 9. REPLACE THE OLD COMPOSITE UNIQUE INDEX
-- =========================================================

SET @reservation_unique_index = (
    SELECT INDEX_NAME
    FROM (
        SELECT
            INDEX_NAME,
            GROUP_CONCAT(
                COLUMN_NAME
                ORDER BY SEQ_IN_INDEX
                SEPARATOR ','
            ) AS indexed_columns
        FROM INFORMATION_SCHEMA.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 'RESERVATION'
          AND NON_UNIQUE = 0
        GROUP BY INDEX_NAME
    ) AS indexes_by_columns
    WHERE indexed_columns =
        'Member_ID,Book_ID,Reservation_Status'
    LIMIT 1
);

SET @drop_reservation_unique = IF(
    @reservation_unique_index IS NOT NULL,
    CONCAT(
        'ALTER TABLE `RESERVATION` DROP INDEX `',
        REPLACE(@reservation_unique_index, '`', '``'),
        '`'
    ),
    'SELECT 1'
);

PREPARE drop_reservation_unique_stmt
FROM @drop_reservation_unique;

EXECUTE drop_reservation_unique_stmt;

DEALLOCATE PREPARE drop_reservation_unique_stmt;


-- =========================================================
-- 10. ADD RESERVATION QUEUE LOOKUP INDEX
-- =========================================================

SET @has_reservation_lookup_index = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'RESERVATION'
      AND INDEX_NAME = 'idx_reservation_book_queue'
);

SET @add_reservation_lookup_index = IF(
    @has_reservation_lookup_index = 0,
    'CREATE INDEX `idx_reservation_book_queue`
     ON `RESERVATION`
     (`Book_ID`, `Reservation_Status`,
      `Reservation_Date`, `Queue_Position`)',
    'SELECT 1'
);

PREPARE add_reservation_lookup_index_stmt
FROM @add_reservation_lookup_index;

EXECUTE add_reservation_lookup_index_stmt;

DEALLOCATE PREPARE add_reservation_lookup_index_stmt;


-- =========================================================
-- 11. VERIFY PAYMENT TABLE
-- =========================================================

SELECT
    'SIMULATED_FINE_PAYMENT' AS Added_Table,
    COUNT(*) AS Existing_Payment_Records
FROM SIMULATED_FINE_PAYMENT;
