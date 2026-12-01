USE Library_Management_System;

DROP TRIGGER IF EXISTS trg_issue_validation;
DROP TRIGGER IF EXISTS trg_copy_issued;
DROP TRIGGER IF EXISTS trg_process_return_and_fine;
DROP TRIGGER IF EXISTS trg_reservation;

DELIMITER $$

CREATE TRIGGER trg_issue_validation
BEFORE INSERT ON ISSUE_RECORD
FOR EACH ROW
BEGIN
    DECLARE v_copy_status VARCHAR(20);
    DECLARE v_member_status VARCHAR(20);
    DECLARE v_existing_book INT;
    DECLARE v_lost_count INT;
    DECLARE v_lost_offset INT;
    DECLARE v_suspension_start DATE;
    DECLARE v_max_books INT;
    DECLARE v_current_books INT;
    DECLARE v_overdue_count INT;
    DECLARE v_book_type_id INT;
    DECLARE v_type_limit INT;
    DECLARE v_current_type_books INT;
    DECLARE v_loan_period INT;
    DECLARE v_category_name VARCHAR(50);
    DECLARE v_book_type_name VARCHAR(50);

    SELECT Status INTO v_copy_status FROM COPY WHERE Copy_ID = NEW.Copy_ID;
    IF v_copy_status IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Physical copy does not exist.';
    END IF;

    IF v_copy_status <> 'Available' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Physical copy is not available.';
    END IF;

    SELECT Borrowing_Status INTO v_member_status
    FROM MEMBER WHERE Member_ID = NEW.Member_ID;

    IF v_member_status IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member does not exist.';
    END IF;

    IF v_member_status <> 'Active' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member borrowing privileges are not active.';
    END IF;

    SELECT MC.Category_Name INTO v_category_name
    FROM MEMBER M JOIN MEMBER_CATEGORY MC ON M.Category_ID=MC.Category_ID
    WHERE M.Member_ID=NEW.Member_ID;

    SELECT COUNT(*) INTO v_lost_count
    FROM ISSUE_RECORD IR
    JOIN COPY C ON C.Copy_ID=IR.Copy_ID
    WHERE IR.Member_ID=NEW.Member_ID
      AND C.Status='Lost'
      AND IR.Return_Date IS NOT NULL
      AND IR.Issue_ID=(
          SELECT IR2.Issue_ID
          FROM ISSUE_RECORD IR2
          WHERE IR2.Copy_ID=IR.Copy_ID
          ORDER BY IR2.Return_Date DESC, IR2.Issue_Date DESC, IR2.Issue_ID DESC
          LIMIT 1
      );

    IF v_lost_count >= 3 THEN
        SET v_lost_offset=MOD(v_lost_count,3);

        SELECT IR.Return_Date INTO v_suspension_start
        FROM ISSUE_RECORD IR
        JOIN COPY C ON C.Copy_ID=IR.Copy_ID
        WHERE IR.Member_ID=NEW.Member_ID
          AND C.Status='Lost'
          AND IR.Return_Date IS NOT NULL
          AND IR.Issue_ID=(
              SELECT IR2.Issue_ID
              FROM ISSUE_RECORD IR2
              WHERE IR2.Copy_ID=IR.Copy_ID
              ORDER BY IR2.Return_Date DESC, IR2.Issue_Date DESC, IR2.Issue_ID DESC
              LIMIT 1
          )
        ORDER BY IR.Return_Date DESC, IR.Issue_Date DESC, IR.Issue_ID DESC
        LIMIT v_lost_offset,1;

        IF CURDATE()<DATE_ADD(v_suspension_start,INTERVAL 3 MONTH) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member is suspended for three months after losing three books.';
        END IF;
    END IF;

    SELECT COUNT(*) INTO v_existing_book
    FROM ISSUE_RECORD IR
    JOIN COPY C ON C.Copy_ID=IR.Copy_ID
    JOIN COPY NEW_C ON NEW_C.Copy_ID=NEW.Copy_ID
    WHERE IR.Member_ID=NEW.Member_ID
      AND C.Book_ID=NEW_C.Book_ID
      AND IR.Return_Date IS NULL;

    IF v_existing_book > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member already has an unreturned copy of this book.';
    END IF;

    SELECT COUNT(*) INTO v_overdue_count
    FROM ISSUE_RECORD
    WHERE Member_ID=NEW.Member_ID
      AND Return_Date IS NULL
      AND Due_Date < NEW.Issue_Date;

    IF v_overdue_count > 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member has overdue books outstanding.';
    END IF;

    SELECT MC.Max_Books INTO v_max_books
    FROM MEMBER_CATEGORY MC
    JOIN MEMBER M ON M.Category_ID=MC.Category_ID
    WHERE M.Member_ID=NEW.Member_ID;

    SELECT COUNT(*) INTO v_current_books
    FROM ISSUE_RECORD
    WHERE Member_ID=NEW.Member_ID AND Return_Date IS NULL;

    IF v_current_books >= v_max_books THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member reached maximum allowed issue limit.';
    END IF;

    SELECT B.Book_Type_ID, BT.Type_Name INTO v_book_type_id, v_book_type_name
    FROM COPY C
    JOIN BOOK B ON C.Book_ID=B.Book_ID
    JOIN BOOK_TYPE BT ON B.Book_Type_ID=BT.Book_Type_ID
    WHERE C.Copy_ID=NEW.Copy_ID;

    IF v_book_type_name='Reference' AND v_category_name<>'Faculty' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Reference books are reserved for faculty members.';
    END IF;

    SELECT Max_Books INTO v_type_limit
    FROM CATEGORY_BOOK_LIMIT
    WHERE Category_ID=(SELECT Category_ID FROM MEMBER WHERE Member_ID=NEW.Member_ID)
      AND Book_Type_ID=v_book_type_id;

    IF v_type_limit IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: No borrowing limit defined for this book type.';
    END IF;

    SELECT COUNT(*) INTO v_current_type_books
    FROM ISSUE_RECORD IR
    JOIN COPY C ON IR.Copy_ID=C.Copy_ID
    JOIN BOOK B ON C.Book_ID=B.Book_ID
    WHERE IR.Member_ID=NEW.Member_ID
      AND IR.Return_Date IS NULL
      AND B.Book_Type_ID=v_book_type_id;

    IF v_current_type_books >= v_type_limit THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Member reached the limit for this book type.';
    END IF;

    SELECT MC.Loan_Period INTO v_loan_period
    FROM MEMBER M JOIN MEMBER_CATEGORY MC ON M.Category_ID=MC.Category_ID
    WHERE M.Member_ID=NEW.Member_ID;

    IF v_book_type_name='Reference'
       AND NEW.Due_Date <> DATE_ADD(NEW.Issue_Date, INTERVAL 1 DAY) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Reference books are due the next calendar day.';
    ELSEIF v_book_type_name<>'Reference'
       AND NEW.Due_Date <> DATE_ADD(NEW.Issue_Date, INTERVAL v_loan_period DAY) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Cannot issue: Due date does not match member loan period.';
    END IF;
END$$

CREATE TRIGGER trg_copy_issued
AFTER INSERT ON ISSUE_RECORD
FOR EACH ROW
BEGIN
    UPDATE COPY SET Status='Issued' WHERE Copy_ID=NEW.Copy_ID;
END$$

CREATE TRIGGER trg_process_return_and_fine
AFTER UPDATE ON ISSUE_RECORD
FOR EACH ROW
BEGIN
    DECLARE v_late_days INT;
    DECLARE v_copy_status VARCHAR(20);
    DECLARE v_book_price DECIMAL(10,2);
    IF OLD.Return_Date IS NULL AND NEW.Return_Date IS NOT NULL THEN
        SELECT Status INTO v_copy_status FROM COPY WHERE Copy_ID=NEW.Copy_ID;
        SET v_late_days=GREATEST(DATEDIFF(NEW.Return_Date,NEW.Due_Date),0);

        IF v_copy_status='Lost' THEN
            SELECT B.Price INTO v_book_price
            FROM COPY C JOIN BOOK B ON B.Book_ID=C.Book_ID
            WHERE C.Copy_ID=NEW.Copy_ID;

            INSERT INTO FINE(Issue_ID,Fine_Amount,Days_Late,Payment_Status,Payment_Date)
            VALUES(NEW.Issue_ID,v_book_price+(v_late_days*1.00*0.10),v_late_days,'Unpaid',NULL);
        ELSE
            UPDATE COPY SET Status='Available' WHERE Copy_ID=NEW.Copy_ID;

            IF v_late_days > 0 THEN
                INSERT INTO FINE(Issue_ID,Fine_Amount,Days_Late,Payment_Status,Payment_Date)
                VALUES(NEW.Issue_ID,v_late_days*1.00,v_late_days,'Unpaid',NULL);
            END IF;
        END IF;
    END IF;
END$$

-- After migrations 07-09, sql/09_reservation_hold_enforcement.sql replaces this
-- trigger with a hold-aware version. This canonical version cannot reference
-- RESERVATION_HOLD because that table is created later by migration 07.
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
    FROM COPY WHERE Book_ID=NEW.Book_ID AND Status='Available';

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

SHOW TRIGGERS;