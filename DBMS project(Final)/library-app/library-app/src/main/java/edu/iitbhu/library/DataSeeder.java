package edu.iitbhu.library;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the USER_ACCOUNT table if missing and optionally provisions initial
 * accounts from explicitly configured environment variables.
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private final JdbcTemplate jdbc;
    private final Environment environment;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public DataSeeder(JdbcTemplate jdbc, Environment environment) {
        this.jdbc = jdbc;
        this.environment = environment;
    }

    @Override
    public void run(String... args) {
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS USER_ACCOUNT (" +
            " Username VARCHAR(50) PRIMARY KEY," +
            " Password_Hash VARCHAR(255) NOT NULL," +
            " Role VARCHAR(10) NOT NULL," +
            " Member_ID INT NULL," +
            " Employee_ID INT NULL," +
            " CHECK (Role IN ('staff','student'))," +
            " CHECK ((Role='staff' AND Employee_ID IS NOT NULL AND Member_ID IS NULL)" +
            "     OR (Role='student' AND Member_ID IS NOT NULL AND Employee_ID IS NULL))," +
            " FOREIGN KEY (Member_ID) REFERENCES MEMBER(Member_ID)," +
            " FOREIGN KEY (Employee_ID) REFERENCES LIBRARY_STAFF(Employee_ID)" +
            ") ENGINE=InnoDB");

        bootstrapAccount("LIBRARY_BOOTSTRAP_STAFF_USERNAME",
            "LIBRARY_BOOTSTRAP_STAFF_PASSWORD", "LIBRARY_BOOTSTRAP_STAFF_EMPLOYEE_ID", "staff");
        boolean memberBootstrapConfigured =
            environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_USERNAME") != null
                || environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_PASSWORD") != null
                || environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_ID") != null;
        if (memberBootstrapConfigured) {
            bootstrapAccount("LIBRARY_BOOTSTRAP_MEMBER_USERNAME",
                "LIBRARY_BOOTSTRAP_MEMBER_PASSWORD", "LIBRARY_BOOTSTRAP_MEMBER_ID", "student");
        } else {
            bootstrapAccount("LIBRARY_BOOTSTRAP_STUDENT_USERNAME",
                "LIBRARY_BOOTSTRAP_STUDENT_PASSWORD", "LIBRARY_BOOTSTRAP_STUDENT_MEMBER_ID", "student");
        }
    }

    private void bootstrapAccount(String usernameKey, String passwordKey, String linkedIdKey, String role) {
        String username = environment.getProperty(usernameKey);
        String password = environment.getProperty(passwordKey);
        String linkedId = environment.getProperty(linkedIdKey);

        if (username == null && password == null && linkedId == null) {
            return;
        }

        if (username == null || username.isBlank()
                || password == null || password.isBlank()
                || linkedId == null || linkedId.isBlank()) {
            throw new IllegalStateException("Incomplete bootstrap configuration for the " + role + " account.");
        }

        int id;
        try {
            id = Integer.parseInt(linkedId);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("The linked ID for the " + role + " bootstrap account must be an integer.");
        }

        Integer memberId = "student".equals(role) ? id : null;
        Integer employeeId = "staff".equals(role) ? id : null;
        jdbc.update(
            "INSERT INTO USER_ACCOUNT (Username, Password_Hash, Role, Member_ID, Employee_ID) " +
            "VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE Username=Username",
            username, encoder.encode(password), role, memberId, employeeId);
    }
}
