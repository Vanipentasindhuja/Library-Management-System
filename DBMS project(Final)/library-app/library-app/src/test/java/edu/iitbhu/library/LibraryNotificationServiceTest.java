package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

class LibraryNotificationServiceTest {

    @Test
    void queuesEmailOnlyAfterMemberOptInAndUsesAValidRegisteredAddress() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        TransactionStatus status = org.mockito.Mockito.mock(TransactionStatus.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), any()))
            .thenReturn(1);
        when(jdbc.queryForList(contains("MEMBER_NOTIFICATION_PREFERENCE"), eq(24)))
            .thenReturn(List.of(Map.of("Email_Opt_In", 1)));
        when(jdbc.queryForList(contains("FROM MEMBER_EMAIL"), eq(24)))
            .thenReturn(List.of(
                Map.of("Email", "not-an-address"),
                Map.of("Email", "member@example.com")));

        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "Your_email",
            "configured-secret-not-logged", "Your_email");

        service.queueMemberNotification(24, "PAYMENT_RECEIPT:9", "PAYMENT_RECEIPT", "Receipt", "Body");

        verify(jdbc).update(
            contains("INSERT INTO EMAIL_OUTBOX"),
            eq(24), eq("PAYMENT_RECEIPT:9"), eq("member@example.com"), eq("Receipt"), eq("Body"));
        verify(mailSender, never()).send(any(org.springframework.mail.SimpleMailMessage.class));
    }

    @Test
    void notificationWriteFailureDoesNotEscapeToTheBusinessAction() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        TransactionStatus status = org.mockito.Mockito.mock(TransactionStatus.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), any()))
            .thenReturn(1);
        when(jdbc.update(contains("INSERT INTO LIBRARY_NOTIFICATION"), any(Object[].class)))
            .thenThrow(new DataAccessResourceFailureException("notification table unavailable"));

        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "", "", "");

        assertDoesNotThrow(() -> service.queueMemberNotification(
            24, "RESERVATION_READY:9", "RESERVATION_READY", "Ready", "Body"));
    }

    @Test
    void missingCredentialsDisableDeliveryWithoutContactingSmtp() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "", "", "Your_email");

        service.dispatchPendingEmails();

        org.junit.jupiter.api.Assertions.assertFalse(service.isMailConfigured());
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), any());
        verify(mailSender, never()).send(any(org.springframework.mail.SimpleMailMessage.class));
    }

    @Test
    void optedOutMemberGetsNoEmailOutboxEntry() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        TransactionStatus status = org.mockito.Mockito.mock(TransactionStatus.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), any()))
            .thenReturn(1);
        when(jdbc.queryForList(contains("MEMBER_NOTIFICATION_PREFERENCE"), eq(24)))
            .thenReturn(List.of(Map.of("Email_Opt_In", false)));

        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "Your_email",
            "unit-test-password", "Your_email");

        service.queueMemberNotification(24, "DUE_REMINDER:2:2026-10-29", "DUE_REMINDER", "Due", "Tomorrow");

        verify(jdbc).update(
            contains("INSERT INTO LIBRARY_NOTIFICATION"),
            eq(24), eq("DUE_REMINDER:2:2026-10-29"), eq("DUE_REMINDER"), eq("Due"), eq("Tomorrow"));
        verify(jdbc, never()).update(
            contains("INSERT INTO EMAIL_OUTBOX"), any(Object[].class));
    }

    @Test
    void queuesMonthlyReminderForEachUnpaidFineUsingAnIdempotentEventKey() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        TransactionStatus status = org.mockito.Mockito.mock(TransactionStatus.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), any()))
            .thenReturn(1);
        when(jdbc.queryForList(contains("FROM FINE F JOIN ISSUE_RECORD IR")))
            .thenReturn(List.of(Map.of("Fine_ID", 55, "Fine_Amount", new java.math.BigDecimal("12.00"),
                "Member_ID", 24)));
        when(jdbc.queryForList(contains("FROM MEMBER_NOTIFICATION_PREFERENCE"), eq(24)))
            .thenReturn(List.of(Map.of("Email_Opt_In", 1)));
        when(jdbc.queryForList(contains("FROM MEMBER_EMAIL"), eq(24)))
            .thenReturn(List.of(Map.of("Email", "member@example.com")));

        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "Your_email",
            "configured-secret-not-logged", "Your_email");

        service.queueUnpaidFineReminders();

        verify(jdbc).update(
            contains("INSERT INTO LIBRARY_NOTIFICATION"),
            eq(24), contains("FINE_REMINDER:55:"), eq("FINE_REMINDER"),
            eq("Unpaid library fine reminder"), contains("Rs 12.00"));
        verify(jdbc).update(
            contains("INSERT INTO EMAIL_OUTBOX"),
            eq(24), contains("FINE_REMINDER:55:"), eq("member@example.com"),
            eq("Unpaid library fine reminder"), contains("Rs 12.00"));
    }

    @Test
    void queuesDueTomorrowReminderIncludingBookTitleAndDueDate() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
        JavaMailSender mailSender = org.mockito.Mockito.mock(JavaMailSender.class);
        PlatformTransactionManager transactions =
            org.mockito.Mockito.mock(PlatformTransactionManager.class);
        TransactionStatus status = org.mockito.Mockito.mock(TransactionStatus.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), any()))
            .thenReturn(1);
        when(jdbc.queryForList(contains("FROM ISSUE_RECORD IR JOIN COPY C")))
            .thenReturn(List.of(Map.of(
                "Issue_ID", 72, "Member_ID", 24, "Title", "Distributed Systems",
                "Due_Date", java.sql.Date.valueOf("2026-11-02"))));
        when(jdbc.queryForList(contains("FROM MEMBER_NOTIFICATION_PREFERENCE"), eq(24)))
            .thenReturn(List.of(Map.of("Email_Opt_In", 1)));
        when(jdbc.queryForList(contains("FROM MEMBER_EMAIL"), eq(24)))
            .thenReturn(List.of(Map.of("Email", "member@example.com")));

        LibraryNotificationService service = new LibraryNotificationService(
            jdbc, mailSender, transactions, "Your_email",
            "configured-secret-not-logged", "Your_email");

        service.queueDueDateReminders();

        verify(jdbc).update(
            contains("INSERT INTO EMAIL_OUTBOX"),
            eq(24), eq("DUE_REMINDER:72:2026-11-02"), eq("member@example.com"),
            eq("Library book due tomorrow"),
            eq("Reminder: \"Distributed Systems\" is due on 2026-11-02."));
    }
}
