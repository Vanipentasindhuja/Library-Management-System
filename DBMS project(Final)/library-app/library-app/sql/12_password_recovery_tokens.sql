-- Apply only after testing sql/12_password_recovery_tokens_test.sql on a
-- disposable database copy. Reset tokens are one-time, short-lived, and stored
-- only as SHA-256 digests. Existing accounts and passwords are not changed.
CREATE TABLE IF NOT EXISTS Library_Management_System.PASSWORD_RESET_TOKEN (
    Token_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Username VARCHAR(50) NOT NULL,
    Token_Hash CHAR(64) NOT NULL UNIQUE,
    Expires_At DATETIME NOT NULL,
    Used_At DATETIME NULL,
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_password_reset_user
        FOREIGN KEY (Username) REFERENCES Library_Management_System.USER_ACCOUNT(Username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    INDEX idx_password_reset_user_expiry (Username, Expires_At),
    INDEX idx_password_reset_expiry_used (Expires_At, Used_At)
) ENGINE=InnoDB;

SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA='Library_Management_System' AND TABLE_NAME='PASSWORD_RESET_TOKEN'
ORDER BY ORDINAL_POSITION;
