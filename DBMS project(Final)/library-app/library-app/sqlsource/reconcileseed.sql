USE Library_Management_System;

/* CSV loading is intentionally done before triggers are installed.
   Preserve imported Lost states, reconcile open loans, and release stale Issued states. */

UPDATE COPY C
JOIN (
    SELECT DISTINCT Copy_ID
    FROM ISSUE_RECORD
    WHERE Return_Date IS NULL
) ActiveIssue ON ActiveIssue.Copy_ID=C.Copy_ID
SET C.Status='Issued';

UPDATE COPY C
SET C.Status='Available'
WHERE C.Status='Issued'
  AND NOT EXISTS (
      SELECT 1
      FROM ISSUE_RECORD IR
      WHERE IR.Copy_ID=C.Copy_ID
        AND IR.Return_Date IS NULL
  );

/* Useful integrity checks */
SELECT 'Books' AS Table_Name, COUNT(*) AS Row_Count FROM BOOK
UNION ALL SELECT 'Authors', COUNT(*) FROM AUTHOR
UNION ALL SELECT 'Copies', COUNT(*) FROM COPY
UNION ALL SELECT 'Members', COUNT(*) FROM MEMBER
UNION ALL SELECT 'Issues', COUNT(*) FROM ISSUE_RECORD
UNION ALL SELECT 'Fines', COUNT(*) FROM FINE
UNION ALL SELECT 'Reservations', COUNT(*) FROM RESERVATION;

SELECT Status, COUNT(*) AS Number_of_Copies
FROM COPY
GROUP BY Status;

SELECT COUNT(*) AS Total_Issues
FROM ISSUE_RECORD;

SELECT COUNT(*) AS Currently_Issued
FROM ISSUE_RECORD
WHERE Return_Date IS NULL;

SELECT *
FROM ISSUE_RECORD
LIMIT 10;

SELECT COUNT(*) AS Returned
FROM ISSUE_RECORD
WHERE Return_Date IS NOT NULL;