USE Library_Management_System_test;

-- Requires sql/07_workflow_features.sql. This migration adds opt-in preferences
-- and retry timing without changing existing members, emails, or outbox rows.
CREATE TABLE IF NOT EXISTS MEMBER_NOTIFICATION_PREFERENCE (
    Member_ID INT NOT NULL PRIMARY KEY,
    Email_Opt_In TINYINT(1) NOT NULL DEFAULT 0,
    Updated_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT chk_member_email_opt_in CHECK (Email_Opt_In IN (0,1)),
    CONSTRAINT fk_notification_preference_member FOREIGN KEY (Member_ID)
        REFERENCES MEMBER(Member_ID)
        ON UPDATE CASCADE ON DELETE CASCADE
) ENGINE=InnoDB;

SET @has_last_attempt_at = (
    SELECT COUNT(*)
    FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE()
      AND TABLE_NAME='EMAIL_OUTBOX'
      AND COLUMN_NAME='Last_Attempt_At'
);
SET @add_last_attempt_at = IF(
    @has_last_attempt_at=0,
    'ALTER TABLE EMAIL_OUTBOX ADD COLUMN Last_Attempt_At TIMESTAMP NULL',
    'SELECT 1'
);
PREPARE add_last_attempt_at_stmt FROM @add_last_attempt_at;
EXECUTE add_last_attempt_at_stmt;
DEALLOCATE PREPARE add_last_attempt_at_stmt;

SELECT 'MEMBER_NOTIFICATION_PREFERENCE' AS Added_Table,
       COUNT(*) AS Opted_In_Members
FROM MEMBER_NOTIFICATION_PREFERENCE
WHERE Email_Opt_In=1;

SELECT 'EMAIL_OUTBOX' AS Updated_Table,
       COUNT(*) AS Existing_Outbox_Records,
       SUM(Last_Attempt_At IS NOT NULL) AS Records_WithAttemptTime
FROM EMAIL_OUTBOX;
