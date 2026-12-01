USE Library_Management_System;

/* =========================
   DEMO / VERIFICATION QUERIES
   ========================= */

SHOW TABLES;
SHOW TRIGGERS;

/* 1. Books with section and type */
SELECT B.Book_ID, B.Title, S.Section_Name, BT.Type_Name
FROM BOOK B
JOIN SECTION S ON B.Section_ID=S.Section_ID
JOIN BOOK_TYPE BT ON B.Book_Type_ID=BT.Book_Type_ID
ORDER BY B.Book_ID
LIMIT 20;

/* 2. Authors of books */
SELECT B.Title,
       GROUP_CONCAT(CONCAT(A.First_Name,' ',A.Last_Name)
                    ORDER BY A.Author_ID SEPARATOR ', ') AS Authors
FROM BOOK B
JOIN BOOK_AUTHOR BA ON B.Book_ID=BA.Book_ID
JOIN AUTHOR A ON BA.Author_ID=A.Author_ID
GROUP BY B.Book_ID, B.Title
ORDER BY B.Book_ID
LIMIT 20;

/* 3. Currently issued books */
SELECT IR.Issue_ID,
       M.Member_ID,
       CONCAT(M.First_Name,' ',M.Last_Name) AS Member_Name,
       B.Title,
       IR.Issue_Date,
       IR.Due_Date
FROM ISSUE_RECORD IR
JOIN MEMBER M ON IR.Member_ID=M.Member_ID
JOIN COPY C ON IR.Copy_ID=C.Copy_ID
JOIN BOOK B ON C.Book_ID=B.Book_ID
WHERE IR.Return_Date IS NULL
ORDER BY IR.Due_Date
LIMIT 30;

/* 4. Fine summary */
SELECT COUNT(*) AS Fine_Count,
       SUM(Fine_Amount) AS Total_Fine,
       SUM(CASE WHEN Payment_Status='Paid' THEN Fine_Amount ELSE 0 END) AS Paid_Fine,
       SUM(CASE WHEN Payment_Status='Unpaid' THEN Fine_Amount ELSE 0 END) AS Unpaid_Fine
FROM FINE;

/* 5. Most borrowed books */
SELECT B.Book_ID, B.Title, COUNT(*) AS Times_Issued
FROM ISSUE_RECORD IR
JOIN COPY C ON IR.Copy_ID=C.Copy_ID
JOIN BOOK B ON C.Book_ID=B.Book_ID
GROUP BY B.Book_ID, B.Title
ORDER BY Times_Issued DESC
LIMIT 10;

/* 6. Reservation queues */
SELECT R.Book_ID, B.Title, R.Reservation_ID, R.Member_ID,
       R.Queue_Position, R.Reservation_Status
FROM RESERVATION R
JOIN BOOK B ON R.Book_ID=B.Book_ID
ORDER BY R.Book_ID, R.Queue_Position;

/* 7. Issue tests should use a currently Available copy and an eligible Active member.
   Reference copies are Faculty-only and due the next calendar day. Use the staff
   Issue Book form to exercise validation and avoid stale fixed IDs. */

/* 8. Trigger test: return late; should create a ₹1/day fine.
   -- UPDATE ISSUE_RECORD SET Return_Date='2026-10-01' WHERE Issue_ID=999999;
   -- SELECT * FROM FINE WHERE Issue_ID=999999;
*/

SELECT
    C.Copy_ID,
    C.Book_ID,
    B.Title
FROM COPY C
JOIN BOOK B
    ON C.Book_ID = B.Book_ID
WHERE C.Status = 'Issued'
LIMIT 10;

SELECT
    M.Member_ID,
    M.First_Name,
    M.Last_Name,
    MC.Category_Name,
    MC.Loan_Period,
    MC.Max_Books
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
LIMIT 10;



SELECT
    C.Copy_ID,
    C.Status
FROM COPY C
WHERE C.Book_ID = 1007;

SELECT MAX(Reservation_ID) AS Last_Reservation_ID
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
    80049,
    30090,
    1007,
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
    R.Reservation_Date,
    R.Queue_Position,
    R.Reservation_Status
FROM RESERVATION R
JOIN MEMBER M
    ON R.Member_ID = M.Member_ID
JOIN BOOK B
    ON R.Book_ID = B.Book_ID
WHERE R.Member_ID = 30090
  AND R.Book_ID = 1007;