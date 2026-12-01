package edu.iitbhu.library;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class LibraryNotificationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LibraryNotificationService.class);
    private static final int MAX_ATTEMPTS = 3;

    private final JdbcTemplate jdbc;
    private final JavaMailSender mailSender;
    private final TransactionTemplate transactions;
    private final String senderAddress;
    private final boolean mailConfigured;

    public LibraryNotificationService(
            JdbcTemplate jdbc,
            JavaMailSender mailSender,
            PlatformTransactionManager transactionManager,
            @Value("${spring.mail.username:}") String username,
            @Value("${spring.mail.password:}") String password,
            @Value("${library.mail.from:}") String senderAddress) {
        this.jdbc = jdbc;
        this.mailSender = mailSender;
        this.transactions = new TransactionTemplate(transactionManager);
        this.senderAddress = senderAddress;
        this.mailConfigured = EmailAddressValidator.isValid(username)
            && password != null && !password.isBlank()
            && EmailAddressValidator.isValid(senderAddress);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reportConfiguration() {
        LOGGER.info("Library email delivery is {}.",
            mailConfigured ? "configured" : "not configured");
    }

    public boolean isMailConfigured() {
        return mailConfigured;
    }

    public void queueMemberNotification(
            int memberId, String eventKey, String type, String subject, String message) {
        try {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                // The caller's business transaction must not be rolled back just because the
                // optional notification/outbox write failed.
                queueMemberNotificationInternal(memberId, eventKey, type, subject, message);
            } else {
                transactions.executeWithoutResult(status ->
                    queueMemberNotificationInternal(memberId, eventKey, type, subject, message));
            }
        } catch (DataAccessException e) {
            LOGGER.warn("Library notification {} could not be queued; the business action was kept.",
                eventKey);
        }
    }

    private void queueMemberNotificationInternal(
            int memberId, String eventKey, String type, String subject, String message) {
        if (tableExists("LIBRARY_NOTIFICATION")) {
            jdbc.update(
                "INSERT INTO LIBRARY_NOTIFICATION " +
                "(Member_ID, Event_Key, Notification_Type, Subject, Message) VALUES (?,?,?,?,?) " +
                "ON DUPLICATE KEY UPDATE Event_Key=VALUES(Event_Key)",
                memberId, eventKey, type, subject, message);
        }

        if (!tableExists("MEMBER_NOTIFICATION_PREFERENCE")
                || !tableExists("MEMBER_EMAIL")
                || !tableExists("EMAIL_OUTBOX")) {
            return;
        }
        List<Map<String, Object>> preference = jdbc.queryForList(
            "SELECT Email_Opt_In FROM MEMBER_NOTIFICATION_PREFERENCE WHERE Member_ID=?",
            memberId);
        if (preference.isEmpty() || !isOptedIn(preference.get(0).get("Email_Opt_In"))) {
            return;
        }
        List<Map<String, Object>> addresses = jdbc.queryForList(
            "SELECT Email FROM MEMBER_EMAIL WHERE Member_ID=? ORDER BY Email",
            memberId);
        String recipient = addresses.stream()
            .map(row -> (String) row.get("Email"))
            .filter(EmailAddressValidator::isValid)
            .findFirst().orElse(null);
        if (recipient == null) {
            return;
        }
        jdbc.update(
            "INSERT INTO EMAIL_OUTBOX " +
            "(Member_ID, Event_Key, Recipient, Subject, Message) VALUES (?,?,?,?,?) " +
            "ON DUPLICATE KEY UPDATE Event_Key=VALUES(Event_Key)",
            memberId, eventKey, recipient, subject, message);
    }

    @Scheduled(cron = "${library.notifications.due-reminder-cron:0 0 9 * * *}", zone = "Asia/Kolkata")
    public void queueDueDateReminders() {
        if (!tableExists("LIBRARY_NOTIFICATION")
                || !tableExists("MEMBER_NOTIFICATION_PREFERENCE")
                || !tableExists("MEMBER_EMAIL")
                || !tableExists("EMAIL_OUTBOX")) {
            return;
        }
        List<Map<String, Object>> dueTomorrow = jdbc.queryForList(
            "SELECT IR.Issue_ID, IR.Member_ID, B.Title, IR.Due_Date " +
            "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
            "JOIN BOOK B ON B.Book_ID=C.Book_ID " +
            "WHERE IR.Return_Date IS NULL AND IR.Due_Date=DATE_ADD(CURDATE(), INTERVAL 1 DAY) " +
            "ORDER BY IR.Issue_ID");
        for (Map<String, Object> row : dueTomorrow) {
            int issueId = ((Number) row.get("Issue_ID")).intValue();
            int memberId = ((Number) row.get("Member_ID")).intValue();
            String title = (String) row.get("Title");
            LocalDate dueDate = ((java.sql.Date) row.get("Due_Date")).toLocalDate();
            queueMemberNotification(
                memberId,
                "DUE_REMINDER:" + issueId + ":" + dueDate,
                "DUE_REMINDER",
                "Library book due tomorrow",
                "Reminder: \"" + title + "\" is due on " + dueDate + ".");
        }
    }

    @Scheduled(cron = "${library.notifications.fine-reminder-cron:0 15 9 1 * *}", zone = "Asia/Kolkata")
    public void queueUnpaidFineReminders() {
        if (!tableExists("LIBRARY_NOTIFICATION")
                || !tableExists("MEMBER_NOTIFICATION_PREFERENCE")
                || !tableExists("MEMBER_EMAIL")
                || !tableExists("EMAIL_OUTBOX")) {
            return;
        }
        List<Map<String, Object>> unpaidFines = jdbc.queryForList(
            "SELECT F.Fine_ID, F.Fine_Amount, IR.Member_ID " +
            "FROM FINE F JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
            "WHERE F.Payment_Status='Unpaid' AND F.Fine_Amount>0 " +
            "ORDER BY F.Fine_ID");
        String reminderMonth = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))
            .withDayOfMonth(1).toString().substring(0, 7);
        for (Map<String, Object> row : unpaidFines) {
            int fineId = ((Number) row.get("Fine_ID")).intValue();
            int memberId = ((Number) row.get("Member_ID")).intValue();
            String amount = row.get("Fine_Amount").toString();
            queueMemberNotification(
                memberId,
                "FINE_REMINDER:" + fineId + ":" + reminderMonth,
                "FINE_REMINDER",
                "Unpaid library fine reminder",
                "Your library fine of Rs " + amount + " remains unpaid. Please contact library staff for payment.");
        }
    }

    @Scheduled(fixedDelayString = "${library.mail.dispatch-delay-ms:60000}")
    public synchronized void dispatchPendingEmails() {
        if (!mailConfigured || !tableExists("EMAIL_OUTBOX")
                || !columnExists("EMAIL_OUTBOX", "Last_Attempt_At")) {
            return;
        }
        List<Map<String, Object>> pending = jdbc.queryForList(
            "SELECT E.Email_ID, E.Recipient, E.Subject, E.Message FROM EMAIL_OUTBOX E " +
            "JOIN MEMBER_NOTIFICATION_PREFERENCE P ON P.Member_ID=E.Member_ID " +
            "WHERE E.Delivery_Status='Pending' AND E.Attempts<? AND P.Email_Opt_In=1 " +
            "AND (E.Last_Attempt_At IS NULL OR E.Last_Attempt_At<DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 5 MINUTE)) " +
            "ORDER BY E.Email_ID LIMIT 20",
            MAX_ATTEMPTS);
        for (Map<String, Object> row : pending) {
            long emailId = ((Number) row.get("Email_ID")).longValue();
            Integer attempts = claimEmail(emailId);
            if (attempts == null) {
                continue;
            }
            try {
                SimpleMailMessage mail = new SimpleMailMessage();
                mail.setFrom(senderAddress);
                mail.setTo((String) row.get("Recipient"));
                mail.setSubject((String) row.get("Subject"));
                mail.setText((String) row.get("Message"));
                mailSender.send(mail);
                jdbc.update(
                    "UPDATE EMAIL_OUTBOX SET Delivery_Status='Sent', Sent_At=CURRENT_TIMESTAMP, " +
                    "Last_Error=NULL WHERE Email_ID=? AND Delivery_Status='Pending'",
                    emailId);
            } catch (MailException e) {
                String deliveryStatus = attempts >= MAX_ATTEMPTS ? "Failed" : "Pending";
                jdbc.update(
                    "UPDATE EMAIL_OUTBOX SET Delivery_Status=?, Last_Error=? " +
                    "WHERE Email_ID=? AND Delivery_Status='Pending'",
                    deliveryStatus, e.getClass().getSimpleName(), emailId);
                LOGGER.warn("Library email delivery failed for outbox item {} on attempt {}/{} ({}).",
                    emailId, attempts, MAX_ATTEMPTS, e.getClass().getSimpleName());
            }
        }
    }

    private Integer claimEmail(long emailId) {
        return transactions.execute(status -> {
            int claimed = jdbc.update(
                "UPDATE EMAIL_OUTBOX SET Attempts=Attempts+1, Last_Attempt_At=CURRENT_TIMESTAMP " +
                "WHERE Email_ID=? AND Delivery_Status='Pending' AND Attempts<? " +
                "AND (Last_Attempt_At IS NULL OR Last_Attempt_At<DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 5 MINUTE)) " +
                "AND EXISTS (SELECT 1 FROM MEMBER_NOTIFICATION_PREFERENCE P " +
                "WHERE P.Member_ID=EMAIL_OUTBOX.Member_ID AND P.Email_Opt_In=1)",
                emailId, MAX_ATTEMPTS);
            if (claimed != 1) {
                return null;
            }
            return jdbc.queryForObject(
                "SELECT Attempts FROM EMAIL_OUTBOX WHERE Email_ID=?", Integer.class, emailId);
        });
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, tableName);
        return count != null && count > 0;
    }

    private boolean columnExists(String tableName, String columnName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns " +
            "WHERE table_schema=DATABASE() AND table_name=? AND column_name=?",
            Integer.class, tableName, columnName);
        return count != null && count > 0;
    }

    private static boolean isOptedIn(Object value) {
        return Boolean.TRUE.equals(value) || value instanceof Number number && number.intValue() == 1;
    }
}
