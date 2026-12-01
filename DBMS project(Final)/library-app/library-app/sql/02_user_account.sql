-- OPTIONAL: the Spring Boot app creates this table automatically at startup (DataSeeder.java).
-- This file exists so you can add USER_ACCOUNT to your schema document / ER diagram.
USE Library_Management_System;

CREATE TABLE IF NOT EXISTS USER_ACCOUNT (
    Username      VARCHAR(50)  PRIMARY KEY,
    Password_Hash VARCHAR(255) NOT NULL,      -- BCrypt hash, never plain text
    Role          VARCHAR(10)  NOT NULL,
    Member_ID     INT NULL,
    Employee_ID   INT NULL,
    CHECK (Role IN ('staff','student')),
    CHECK ((Role='staff'   AND Employee_ID IS NOT NULL AND Member_ID IS NULL)
        OR (Role='student' AND Member_ID   IS NOT NULL AND Employee_ID IS NULL)),
    FOREIGN KEY (Member_ID)   REFERENCES MEMBER(Member_ID),
    FOREIGN KEY (Employee_ID) REFERENCES LIBRARY_STAFF(Employee_ID)
) ENGINE=InnoDB;
