-- Requirement document: fine = Rs 1 per day per book.
-- Your old trigger used v_late_days * 5.00. Run this ONCE in MySQL Workbench.
USE Library_Management_System;

DROP TRIGGER IF EXISTS trg_process_return_and_fine;

DELIMITER $$
CREATE TRIGGER trg_process_return_and_fine
AFTER UPDATE ON ISSUE_RECORD
FOR EACH ROW
BEGIN
    DECLARE v_late_days INT;
    DECLARE v_copy_status VARCHAR(20);
    DECLARE v_book_price DECIMAL(10,2);
    IF OLD.Return_Date IS NULL AND NEW.Return_Date IS NOT NULL THEN
        SELECT Status INTO v_copy_status FROM COPY WHERE Copy_ID=NEW.Copy_ID;
        SET v_late_days = GREATEST(DATEDIFF(NEW.Return_Date, NEW.Due_Date), 0);

        IF v_copy_status='Lost' THEN
            SELECT B.Price INTO v_book_price
            FROM COPY C JOIN BOOK B ON B.Book_ID=C.Book_ID
            WHERE C.Copy_ID=NEW.Copy_ID;

            INSERT INTO FINE(Issue_ID, Fine_Amount, Days_Late, Payment_Status, Payment_Date)
            VALUES (NEW.Issue_ID, v_book_price + (v_late_days * 1.00 * 0.10),
                    v_late_days, 'Unpaid', NULL);
        ELSE
            UPDATE COPY SET Status='Available' WHERE Copy_ID=NEW.Copy_ID;

            IF v_late_days > 0 THEN
                INSERT INTO FINE(Issue_ID, Fine_Amount, Days_Late, Payment_Status, Payment_Date)
                VALUES (NEW.Issue_ID, v_late_days * 1.00, v_late_days, 'Unpaid', NULL);
            END IF;
        END IF;
    END IF;
END$$
DELIMITER ;

-- Do not bulk-rewrite historical FINE rows: the original charge basis and lost-book
-- policy are not established by this trigger correction.

-- Fresh installs use sqlsource/createtrigger.sql or the dataset trigger scripts.
