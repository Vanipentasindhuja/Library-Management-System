-- DEMO HELPER: show a fine through the website.
-- 1) In the Staff portal, issue any available copy and note the Issue ID (call it N).
-- 2) Run this to make that loan look 6 days overdue (replace 74600 with your Issue ID):
USE Library_Management_System;

UPDATE ISSUE_RECORD
SET Issue_Date = DATE_SUB(CURDATE(), INTERVAL 20 DAY),
    Due_Date   = DATE_SUB(CURDATE(), INTERVAL 6 DAY)
WHERE Issue_ID = 74600;

-- 3) In the Staff portal > Return Book, return that Issue ID. Expected fine: Rs 6.
-- 4) Log in as the student and open "My Fines".
