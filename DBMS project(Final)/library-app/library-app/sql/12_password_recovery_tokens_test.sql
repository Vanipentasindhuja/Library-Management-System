-- Test this additive migration on the disposable database before considering
-- sql/12_password_recovery_tokens.sql. Existing accounts/passwords are unchanged.
CREATE TABLE IF NOT EXISTS Library_Management_System_test.PASSWORD_RESET_TOKEN (
    Token_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Username VARCHAR(50) NOT NULL,
    Token_Hash CHAR(64) NOT NULL UNIQUE,
    Expires_At DATETIME NOT NULL,
    Used_At DATETIME NULL,
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_password_reset_user
        FOREIGN KEY (Username) REFERENCES Library_Management_System_test.USER_ACCOUNT(Username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    INDEX idx_password_reset_user_expiry (Username, Expires_At),
    INDEX idx_password_reset_expiry_used (Expires_At, Used_At)
) ENGINE=InnoDB;

SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA='Library_Management_System_test' AND TABLE_NAME='PASSWORD_RESET_TOKEN'
ORDER BY ORDINAL_POSITION;
