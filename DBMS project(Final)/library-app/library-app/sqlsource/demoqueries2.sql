SELECT COUNT(*) FROM BOOK;

SELECT COUNT(*) FROM MEMBER;

SELECT COUNT(*) FROM COPY;

SELECT COUNT(*) FROM ISSUE_RECORD;

SELECT
    B.Book_ID,
    B.Title,
    S.Section_Name,
    BT.Type_Name
FROM BOOK B
JOIN SECTION S
    ON B.Section_ID = S.Section_ID
JOIN BOOK_TYPE BT
    ON B.Book_Type_ID = BT.Book_Type_ID
LIMIT 10;

SELECT
    C.Copy_ID,
    C.Book_ID,
    B.Title,
    C.Status
FROM COPY C
JOIN BOOK B
    ON C.Book_ID = B.Book_ID
WHERE C.Status = 'Available'
LIMIT 5;

SELECT
    M.Member_ID,
    M.First_Name,
    M.Last_Name,
    MC.Category_Name,
    MC.Loan_Period
FROM MEMBER M
JOIN MEMBER_CATEGORY MC
    ON M.Category_ID = MC.Category_ID
WHERE M.Borrowing_Status = 'Active'
AND NOT EXISTS (
    SELECT 1
    FROM ISSUE_RECORD IR
    WHERE IR.Member_ID = M.Member_ID
      AND IR.Return_Date IS NULL
)
LIMIT 5;

-- 
-- Use an Active member and Available copy that satisfy all borrowing limits.
-- Reference copies are Faculty-only; use Z = 1 for Reference, otherwise use
-- the member category's Loan_Period.

INSERT INTO ISSUE_RECORD
(
    Issue_ID,
    Member_ID,
    Copy_ID,
    Employee_ID,
    Issue_Date,
    Due_Date,
    Return_Date
)
VALUES
(
    99999,
    X,
    Y,
    40001,
    CURDATE(),
    DATE_ADD(CURDATE(), INTERVAL Z DAY),
    NULL
);

SELECT Copy_ID, Status
FROM COPY
WHERE Copy_ID = Y;

SELECT
    IR.Issue_ID,
    IR.Member_ID,
    IR.Copy_ID,
    B.Title,
    IR.Issue_Date,
    IR.Due_Date
FROM ISSUE_RECORD IR
JOIN COPY C
    ON IR.Copy_ID = C.Copy_ID
JOIN BOOK B
    ON C.Book_ID = B.Book_ID
WHERE IR.Return_Date IS NULL
AND IR.Due_Date < CURDATE()
LIMIT 5;

SELECT *
FROM FINE
WHERE Issue_ID = YOUR_ISSUE_ID;

UPDATE ISSUE_RECORD
SET Return_Date = CURDATE()
WHERE Issue_ID = YOUR_ISSUE_ID;

SELECT
    Issue_ID,
    Return_Date
FROM ISSUE_RECORD
WHERE Issue_ID = YOUR_ISSUE_ID;

SELECT
    Fine_ID,
    Issue_ID,
    Fine_Amount,
    Days_Late,
    Payment_Status
FROM FINE
WHERE Issue_ID = YOUR_ISSUE_ID;

SELECT
    Copy_ID,
    Status
FROM COPY
WHERE Copy_ID = YOUR_COPY_ID;

-- 

SELECT
    C.Copy_ID,
    C.Book_ID,
    B.Title,
    C.Status
FROM COPY C
JOIN BOOK B
    ON C.Book_ID = B.Book_ID
WHERE C.Copy_ID = 20019;

SELECT
    Copy_ID,
    Status
FROM COPY
WHERE Book_ID = XXXX;

SELECT *
FROM RESERVATION
WHERE Member_ID = 30090
AND Book_ID = XXXX
AND Reservation_Status = 'Active';

SELECT MAX(Reservation_ID) + 1 AS New_Reservation_ID
FROM RESERVATION;

INSERT INTO RESERVATION
(
    Reservation_ID,
    Member_ID,
    Book_ID,
    Reservation_Date,
    Queue_Position,
    Reservation_Status
)
VALUES
(
    YOUR_NEW_ID,
    30090,
    XXXX,
    CURDATE(),
    1,
    'Active'
);

SELECT
    R.Reservation_ID,
    R.Member_ID,
    M.First_Name,
    M.Last_Name,
    R.Book_ID,
    B.Title,
    R.Queue_Position,
    R.Reservation_Status
FROM RESERVATION R
JOIN MEMBER M
    ON R.Member_ID = M.Member_ID
JOIN BOOK B
    ON R.Book_ID = B.Book_ID
WHERE R.Member_ID = 30090
AND R.Book_ID = XXXX;