USE Library_Management_System;

CREATE TABLE IF NOT EXISTS FINE_PAYMENT (
    Payment_Attempt_ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    Fine_ID INT NOT NULL,
    Member_ID INT NOT NULL,
    Razorpay_Order_ID VARCHAR(64) NOT NULL UNIQUE,
    Razorpay_Payment_ID VARCHAR(64) UNIQUE,
    Amount_Paise BIGINT NOT NULL,
    Currency CHAR(3) NOT NULL DEFAULT 'INR',
    Payment_Status VARCHAR(20) NOT NULL DEFAULT 'Created',
    Created_At TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    Paid_At TIMESTAMP NULL,
    CONSTRAINT chk_fine_payment_amount CHECK (Amount_Paise > 0),
    CONSTRAINT chk_fine_payment_currency CHECK (Currency = 'INR'),
    CONSTRAINT chk_fine_payment_status CHECK (Payment_Status IN ('Created','Paid','Failed')),
    CONSTRAINT fk_fine_payment_fine FOREIGN KEY (Fine_ID) REFERENCES FINE(Fine_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CONSTRAINT fk_fine_payment_member FOREIGN KEY (Member_ID) REFERENCES MEMBER(Member_ID)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    INDEX idx_fine_payment_member_status (Member_ID, Payment_Status),
    INDEX idx_fine_payment_fine_status (Fine_ID, Payment_Status)
) ENGINE=InnoDB;
