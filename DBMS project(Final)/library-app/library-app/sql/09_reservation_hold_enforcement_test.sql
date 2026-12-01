USE Library_Management_System_test;

-- Test-database copy of 09_reservation_hold_enforcement.sql.
-- Change only the USE statement when testing against a disposable schema.
-- Run this only after the test database has been restored from a backup and
-- has already received the test versions of migrations 07 and 08.

-- Preflight: all three queries must return zero rows before the unique indexes can be added.
SELECT 'Duplicate ready hold for one copy' AS Preflight_Problem, Copy_ID, COUNT(*) AS Ready_Holds
FROM RESERVATION_HOLD
WHERE Hold_Status='Ready'
GROUP BY Copy_ID
HAVING COUNT(*) > 1;

SELECT 'Duplicate ready hold for one reservation' AS Preflight_Problem, Reservation_ID, COUNT(*) AS Ready_Holds
FROM RESERVATION_HOLD
WHERE Hold_Status='Ready'
GROUP BY Reservation_ID
HAVING COUNT(*) > 1;

SELECT 'Duplicate open loan for one copy' AS Preflight_Problem, Copy_ID, COUNT(*) AS Open_Loans
FROM ISSUE_RECORD
WHERE Return_Date IS NULL
GROUP BY Copy_ID
HAVING COUNT(*) > 1;

DROP TRIGGER IF EXISTS trg_issue_hold_validation;
DROP TRIGGER IF EXISTS trg_reservation_hold_validation;
DROP TRIGGER IF EXISTS trg_copy_hold_status_guard;
DROP TRIGGER IF EXISTS trg_reservation;

DELIMITER $$

CREATE TRIGGER trg_issue_hold_validation
BEFORE INSERT ON ISSUE_RECORD
FOR EACH ROW
BEGIN
    DECLARE v_hold_member INT;
    DECLARE v_hold_expired INT;

    SELECT R.Member_ID, (H.Expires_At <= CURRENT_TIMESTAMP)
    INTO v_hold_member, v_hold_expired
    FROM RESERVATION_HOLD H
    JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID
    WHERE H.Copy_ID=NEW.Copy_ID
      AND H.Hold_Status='Ready'
      AND R.Reservation_Status='Active'
    ORDER BY H.Expires_At, H.Hold_ID
    LIMIT 1;

    IF v_hold_member IS NOT NULL THEN
        IF v_hold_expired = 1 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot issue: Reservation hold has expired and must be released first.';
        ELSEIF v_hold_member <> NEW.Member_ID THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot issue: Physical copy is held for another member reservation.';
        END IF;
    END IF;
END$$

CREATE TRIGGER trg_reservation_hold_validation
BEFORE INSERT ON RESERVATION_HOLD
FOR EACH ROW
BEGIN
    DECLARE v_copy_book INT;
    DECLARE v_copy_status VARCHAR(20);
    DECLARE v_reservation_book INT;
    DECLARE v_reservation_status VARCHAR(20);
    DECLARE v_existing_hold INT;

    IF NEW.Hold_Status='Ready' THEN
        IF NEW.Expires_At <= CURRENT_TIMESTAMP THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Expiry must be in the future.';
        END IF;

        SELECT Book_ID, Status
        INTO v_copy_book, v_copy_status
        FROM COPY
        WHERE Copy_ID=NEW.Copy_ID;

        IF v_copy_book IS NULL THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Physical copy does not exist.';
        END IF;

        IF v_copy_status <> 'Available' THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Physical copy is not available.';
        END IF;

        SELECT Book_ID, Reservation_Status
        INTO v_reservation_book, v_reservation_status
        FROM RESERVATION
        WHERE Reservation_ID=NEW.Reservation_ID;

        IF v_reservation_book IS NULL THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Reservation does not exist.';
        END IF;

        IF v_reservation_status <> 'Active' THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Reservation is not active.';
        END IF;

        IF v_reservation_book <> v_copy_book THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Copy does not belong to the reserved book.';
        END IF;

        SELECT COUNT(*)
        INTO v_existing_hold
        FROM RESERVATION_HOLD
        WHERE Copy_ID=NEW.Copy_ID
          AND Hold_Status='Ready';

        IF v_existing_hold > 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Copy already has a ready hold.';
        END IF;

        SELECT COUNT(*)
        INTO v_existing_hold
        FROM RESERVATION_HOLD
        WHERE Reservation_ID=NEW.Reservation_ID
          AND Hold_Status='Ready';

        IF v_existing_hold > 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot create hold: Reservation already has a ready hold.';
        END IF;
    END IF;
END$$

CREATE TRIGGER trg_copy_hold_status_guard
BEFORE UPDATE ON COPY
FOR EACH ROW
BEGIN
    DECLARE v_hold_count INT;

    IF NEW.Status IN ('Damaged','Lost') AND OLD.Status <> NEW.Status THEN
        SELECT COUNT(*)
        INTO v_hold_count
        FROM RESERVATION_HOLD H
        JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID
        WHERE H.Copy_ID=NEW.Copy_ID
          AND H.Hold_Status='Ready'
          AND R.Reservation_Status='Active'
          AND H.Expires_At>CURRENT_TIMESTAMP;

        IF v_hold_count > 0 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT='Cannot mark a held copy as damaged or lost.';
        END IF;
    END IF;
END$$

-- Replace the canonical reservation trigger so a copy that is only physically
-- available because it is on a ready hold does not block a new queue entry.
CREATE TRIGGER trg_reservation
BEFORE INSERT ON RESERVATION
FOR EACH ROW
BEGIN
    DECLARE v_member_status VARCHAR(20);
    DECLARE v_available_copies INT;
    DECLARE v_existing_reservation INT;
    DECLARE v_next_pos INT;

    SELECT Borrowing_Status INTO v_member_status
    FROM MEMBER WHERE Member_ID=NEW.Member_ID;

    IF v_member_status IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot reserve: Member does not exist.';
    END IF;

    IF v_member_status <> 'Active' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot reserve: Member borrowing privileges are not active.';
    END IF;

    SELECT COUNT(*) INTO v_available_copies
    FROM COPY C
    WHERE C.Book_ID=NEW.Book_ID
      AND C.Status='Available'
      AND NOT EXISTS (
          SELECT 1
          FROM RESERVATION_HOLD H
          JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID
          WHERE H.Copy_ID=C.Copy_ID
            AND H.Hold_Status='Ready'
            AND R.Reservation_Status='Active'
            AND H.Expires_At>CURRENT_TIMESTAMP
      );

    IF v_available_copies > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot reserve: Book currently has an available copy.';
    END IF;

    SELECT COUNT(*) INTO v_existing_reservation
    FROM RESERVATION
    WHERE Member_ID=NEW.Member_ID
      AND Book_ID=NEW.Book_ID
      AND Reservation_Status='Active';

    IF v_existing_reservation > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot reserve: Member already has an active reservation for this book.';
    END IF;

    SELECT IFNULL(MAX(Queue_Position),0)+1 INTO v_next_pos
    FROM RESERVATION
    WHERE Book_ID=NEW.Book_ID AND Reservation_Status='Active';

    SET NEW.Queue_Position=v_next_pos;
END$$

DELIMITER ;

-- Functional unique indexes enforce one ready hold per copy/reservation even
-- when two application requests insert concurrently. They avoid rebuilding
-- RESERVATION_HOLD with a stored generated column, which MySQL 8.0.46 rejects
-- with error 1215 on a table that also has foreign keys and CHECK constraints.
SET @has_ready_copy_index = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE()
      AND TABLE_NAME='RESERVATION_HOLD'
      AND INDEX_NAME='uq_hold_ready_copy'
);
SET @ddl = IF(
    @has_ready_copy_index = 0,
    'CREATE UNIQUE INDEX `uq_hold_ready_copy` ON `RESERVATION_HOLD` ((CASE WHEN `Hold_Status`=''Ready'' THEN `Copy_ID` ELSE NULL END))',
    'SELECT 1'
);
PREPARE add_ready_copy_index FROM @ddl;
EXECUTE add_ready_copy_index;
DEALLOCATE PREPARE add_ready_copy_index;

SET @has_ready_reservation_index = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE()
      AND TABLE_NAME='RESERVATION_HOLD'
      AND INDEX_NAME='uq_hold_ready_reservation'
);
SET @ddl = IF(
    @has_ready_reservation_index = 0,
    'CREATE UNIQUE INDEX `uq_hold_ready_reservation` ON `RESERVATION_HOLD` ((CASE WHEN `Hold_Status`=''Ready'' THEN `Reservation_ID` ELSE NULL END))',
    'SELECT 1'
);
PREPARE add_ready_reservation_index FROM @ddl;
EXECUTE add_ready_reservation_index;
DEALLOCATE PREPARE add_ready_reservation_index;

-- The issue trigger alone uses a consistent read and can let two concurrent
-- inserts see the same copy as Available. This functional unique index allows
-- one open loan per copy and rejects the losing concurrent insert.
SET @has_open_issue_index = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.STATISTICS
    WHERE TABLE_SCHEMA=DATABASE()
      AND TABLE_NAME='ISSUE_RECORD'
      AND INDEX_NAME='uq_open_issue_copy'
);
SET @ddl = IF(
    @has_open_issue_index = 0,
    'CREATE UNIQUE INDEX `uq_open_issue_copy` ON `ISSUE_RECORD` ((CASE WHEN `Return_Date` IS NULL THEN `Copy_ID` ELSE NULL END))',
    'SELECT 1'
);
PREPARE add_open_issue_index FROM @ddl;
EXECUTE add_open_issue_index;
DEALLOCATE PREPARE add_open_issue_index;

SHOW TRIGGERS
WHERE `Trigger` IN (
    'trg_issue_hold_validation',
    'trg_reservation_hold_validation',
    'trg_copy_hold_status_guard',
    'trg_reservation'
);
