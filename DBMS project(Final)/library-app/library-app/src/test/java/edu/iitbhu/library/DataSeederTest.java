package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

class DataSeederTest {

    @Test
    void borrowerLoginLinksToMemberWithoutRequiringStudentSubtype() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Environment environment = mock(Environment.class);
        when(environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_USERNAME")).thenReturn("faculty.borrower");
        when(environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_PASSWORD")).thenReturn("test-only-password");
        when(environment.getProperty("LIBRARY_BOOTSTRAP_MEMBER_ID")).thenReturn("37");

        new DataSeeder(jdbc, environment).run();

        ArgumentCaptor<String> tableSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).execute(tableSql.capture());
        assertTrue(tableSql.getValue().contains("FOREIGN KEY (Member_ID) REFERENCES MEMBER(Member_ID)"));
        assertFalse(tableSql.getValue().contains("REFERENCES STUDENT"));

        ArgumentCaptor<Object[]> accountArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("INSERT INTO USER_ACCOUNT"), accountArgs.capture());
        Object[] args = accountArgs.getValue();
        assertTrue(args[1].toString().startsWith("$2"));
        assertTrue(args[2].equals("student"));
        assertTrue(args[3].equals(37));
        assertTrue(args[4] == null);
    }
}
