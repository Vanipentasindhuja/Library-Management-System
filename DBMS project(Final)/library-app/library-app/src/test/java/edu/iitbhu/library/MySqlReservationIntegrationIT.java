package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.transaction.support.TransactionTemplate;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "MYSQL_IT_URL", matches = ".+")
class MySqlReservationIntegrationIT {

    private static final int GENERAL_BOOK_TYPE = 4;
    private static final int REFERENCE_BOOK_TYPE = 3;

    private final AtomicInteger nextBook = new AtomicInteger(950_000);
    private final AtomicInteger nextCopy = new AtomicInteger(950_000);
    private final AtomicInteger nextReservation = new AtomicInteger(950_000);
    private final AtomicInteger nextIssue = new AtomicInteger(950_000);
    private final List<Integer> createdBooks = new ArrayList<>();

    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private ReservationService reservations;
    private LibraryNotificationService notifications;
    private int employeeId;
    private int memberA;
    private int memberB;
    private int memberC;

    @BeforeAll
    void setUp() {
        String url = System.getenv("MYSQL_IT_URL");
        String username = System.getenv("MYSQL_IT_USERNAME");
        String password = System.getenv("MYSQL_IT_PASSWORD");
        DriverManagerDataSource source = new DriverManagerDataSource(url, username, password);
        dataSource = source;
        jdbc = new JdbcTemplate(source);
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(source);
        transactions = new TransactionTemplate(transactionManager);
        notifications = new LibraryNotificationService(
            jdbc, new JavaMailSenderImpl(), transactionManager, "", "", "");
        reservations = new ReservationService(jdbc, transactionManager, notifications);

        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        assertNotNull(database);
        assertTrue(database.equalsIgnoreCase("Library_Management_System_test"),
            "Refusing to run against " + database);
        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() " +
            "AND TABLE_NAME='RESERVATION_HOLD' AND INDEX_NAME IN " +
            "('uq_hold_ready_copy','uq_hold_ready_reservation') AND NON_UNIQUE=0", Integer.class));

        employeeId = jdbc.queryForObject(
            "SELECT Employee_ID FROM LIBRARY_STAFF ORDER BY Employee_ID LIMIT 1", Integer.class);
        List<Integer> members = jdbc.queryForList(
            "SELECT Member_ID FROM MEMBER WHERE Member_ID IN (30002,30004,30008) " +
            "AND Borrowing_Status='Active' ORDER BY Member_ID", Integer.class);
        assertEquals(3, members.size());
        memberA = members.get(0);
        memberB = members.get(1);
        memberC = members.get(2);

        cleanupStaleFixtures();
    }

    @AfterEach
    void removeFixtures() {
        for (int bookId : createdBooks) {
            cleanupBook(bookId);
        }
        createdBooks.clear();
    }

    @Test
    void databaseAndMigrationObjectsAreLive() {
        assertEquals(4, jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() " +
            "AND TABLE_NAME IN ('RESERVATION_HOLD','EMAIL_OUTBOX','SIMULATED_FINE_PAYMENT'," +
            "'MEMBER_NOTIFICATION_PREFERENCE')", Integer.class));
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM (SELECT Copy_ID FROM RESERVATION_HOLD WHERE Hold_Status='Ready' " +
            "GROUP BY Copy_ID HAVING COUNT(*)>1) d", Integer.class));
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM (SELECT Reservation_ID FROM RESERVATION_HOLD WHERE Hold_Status='Ready' " +
            "GROUP BY Reservation_ID HAVING COUNT(*)>1) d", Integer.class));
    }

    @Test
    void validAndInvalidIssuesUseTheInstalledTriggers() {
        int book = createBook("issue-valid", GENERAL_BOOK_TYPE, "Available", "Available");
        int firstCopy = copiesOf(book).get(0);
        int issueId = insertIssue(firstCopy, memberA, 14);
        assertEquals("Issued", copyStatus(firstCopy));
        assertEquals(issueId, jdbc.queryForObject(
            "SELECT Issue_ID FROM ISSUE_RECORD WHERE Copy_ID=? AND Return_Date IS NULL",
            Integer.class, firstCopy));

        int secondBook = createBook("issue-due-date", GENERAL_BOOK_TYPE, "Available");
        int secondCopy = copiesOf(secondBook).get(0);
        DataAccessException wrongDueDate = assertThrows(DataAccessException.class,
            () -> insertIssue(secondCopy, memberA, 13));
        assertMessageContains(wrongDueDate, "Due date does not match member loan period");

        DataAccessException unavailable = assertThrows(DataAccessException.class,
            () -> insertIssue(firstCopy, memberA, 14));
        assertMessageContains(unavailable, "Physical copy is not available");

        int referenceBook = createBook("reference", REFERENCE_BOOK_TYPE, "Available");
        int referenceCopy = copiesOf(referenceBook).get(0);
        DataAccessException reference = assertThrows(DataAccessException.class,
            () -> insertIssue(referenceCopy, memberA, 1));
        assertMessageContains(reference, "Reference books are reserved for faculty members");
    }

    @Test
    void duplicateReadyHoldsAreRejected() {
        int book = createBook("holds", GENERAL_BOOK_TYPE, "Issued", "Issued");
        List<Integer> copies = copiesOf(book);
        int first = reserve(book, memberA, LocalDate.now().minusDays(2));
        int second = reserve(book, memberB, LocalDate.now().minusDays(1));
        setCopyStatus(copies.get(0), "Available");
        setCopyStatus(copies.get(1), "Available");

        insertHold(first, copies.get(0));
        DataAccessException sameCopy = assertThrows(DataAccessException.class,
            () -> insertHold(second, copies.get(0)));
        assertMessageContains(sameCopy, "Copy already has a ready hold");

        DataAccessException sameReservation = assertThrows(DataAccessException.class,
            () -> insertHold(first, copies.get(1)));
        assertMessageContains(sameReservation, "Reservation already has a ready hold");

        insertHold(second, copies.get(1));
        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION_HOLD WHERE Copy_ID IN (?,?) AND Hold_Status='Ready'",
            Integer.class, copies.get(0), copies.get(1)));
    }

    @Test
    void expiredHoldCancelsItsReservationAndAllocatesTheNextMember() {
        int book = createBook("expiry", GENERAL_BOOK_TYPE, "Issued", "Issued");
        List<Integer> copies = copiesOf(book);
        int first = reserve(book, memberA, LocalDate.now().minusDays(2));
        int second = reserve(book, memberB, LocalDate.now().minusDays(1));
        setCopyStatus(copies.get(0), "Available");

        reservations.allocateAvailableCopy(copies.get(0));
        assertEquals(first, readyHoldReservation(copies.get(0)));

        jdbc.update(
            "UPDATE RESERVATION_HOLD SET Ready_At=DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 4 DAY), " +
            "Expires_At=DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 1 DAY) " +
            "WHERE Copy_ID=? AND Hold_Status='Ready'", copies.get(0));
        reservations.processExpiredHolds();

        assertEquals("Cancelled", reservationStatus(first));
        assertEquals("Expired", holdStatusForReservation(first));
        assertEquals(second, readyHoldReservation(copies.get(0)));
        assertEquals("Active", reservationStatus(second));
    }

    @Test
    void wrongMemberCannotPickUpOrIssueAHeldCopy() {
        int book = createBook("wrong-member", GENERAL_BOOK_TYPE, "Issued");
        int copy = copiesOf(book).get(0);
        int reservation = reserve(book, memberA, LocalDate.now());
        setCopyStatus(copy, "Available");
        reservations.allocateAvailableCopy(copy);

        IllegalArgumentException serviceRejection = assertThrows(IllegalArgumentException.class,
            () -> reservations.validatePickupMember(memberB, copy));
        assertTrue(serviceRejection.getMessage().contains("held for another member"));

        DataAccessException triggerRejection = assertThrows(DataAccessException.class,
            () -> insertIssue(copy, memberB, 14));
        assertMessageContains(triggerRejection, "held for another member");

        int issueId = insertIssue(copy, memberA, 14);
        reservations.completePickupIfHeld(memberA, copy, issueId);
        assertEquals("Fulfilled", reservationStatus(reservation));
        assertEquals("Collected", holdStatusForReservation(reservation));
    }

    @Test
    void cancellationWithAReadyHoldAllocatesTheNextQueueEntry() {
        int book = createBook("cancel", GENERAL_BOOK_TYPE, "Issued", "Issued", "Issued");
        List<Integer> copies = copiesOf(book);
        int first = reserve(book, memberA, LocalDate.now().minusDays(3));
        int second = reserve(book, memberB, LocalDate.now().minusDays(2));
        int third = reserve(book, memberC, LocalDate.now().minusDays(1));
        setCopyStatus(copies.get(0), "Available");

        reservations.allocateAvailableCopy(copies.get(0));
        assertEquals(first, readyHoldReservation(copies.get(0)));

        reservations.cancelReservation(first, memberA);
        assertEquals("Cancelled", reservationStatus(first));
        assertEquals("Cancelled", holdStatusForReservation(first));
        assertEquals(second, readyHoldReservation(copies.get(0)));

        reservations.cancelReservation(second, memberB);
        assertEquals("Cancelled", reservationStatus(second));
        assertEquals("Cancelled", holdStatusForReservation(second));
        assertEquals(third, readyHoldReservation(copies.get(0)));
    }

    @Test
    void heldCopyCannotBeMarkedDamagedOrLost() {
        int book = createBook("damage", GENERAL_BOOK_TYPE, "Issued");
        int copy = copiesOf(book).get(0);
        reserve(book, memberA, LocalDate.now());
        setCopyStatus(copy, "Available");
        reservations.allocateAvailableCopy(copy);

        DataAccessException damaged = assertThrows(DataAccessException.class,
            () -> setCopyStatus(copy, "Damaged"));
        assertMessageContains(damaged, "Cannot mark a held copy as damaged or lost");
        assertEquals("Available", copyStatus(copy));

        DataAccessException lost = assertThrows(DataAccessException.class,
            () -> setCopyStatus(copy, "Lost"));
        assertMessageContains(lost, "Cannot mark a held copy as damaged or lost");
        assertEquals("Available", copyStatus(copy));
    }

    @Test
    void returnReleasesTheCopyAndAllocatesTheNextMember() {
        int book = createBook("return", GENERAL_BOOK_TYPE, "Available");
        int copy = copiesOf(book).get(0);
        int issueId = insertIssue(copy, memberA, 14);
        int nextReservation = reserve(book, memberB, LocalDate.now());

        jdbc.update("UPDATE ISSUE_RECORD SET Return_Date=CURDATE() WHERE Issue_ID=?", issueId);
        assertEquals("Available", copyStatus(copy));
        assertNotNull(jdbc.queryForObject(
            "SELECT Return_Date FROM ISSUE_RECORD WHERE Issue_ID=?", LocalDate.class, issueId));
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM FINE WHERE Issue_ID=?", Integer.class, issueId));

        reservations.allocateAvailableCopy(copy);
        assertEquals(nextReservation, readyHoldReservation(copy));
    }

    @Test
    void notificationAndAllocationFailuresDoNotUndoACommittedReturn() {
        int book = createBook("return-failure", GENERAL_BOOK_TYPE, "Available");
        int copy = copiesOf(book).get(0);
        int issueId = insertIssue(copy, memberA, 14);

        transactions.executeWithoutResult(status -> {
            jdbc.update("UPDATE ISSUE_RECORD SET Return_Date=CURDATE() WHERE Issue_ID=?", issueId);
            notifications.queueMemberNotification(
                -1, "IT_FAIL:" + issueId, "IT_FAIL", "Failure probe", "Failure probe");
        });

        assertNotNull(jdbc.queryForObject(
            "SELECT Return_Date FROM ISSUE_RECORD WHERE Issue_ID=?", LocalDate.class, issueId));
        assertEquals("Available", copyStatus(copy));
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM LIBRARY_NOTIFICATION WHERE Event_Key=?", Integer.class,
            "IT_FAIL:" + issueId));

        assertThrows(DataAccessException.class,
            () -> reservations.allocateAvailableCopy(Integer.MAX_VALUE));
        assertNotNull(jdbc.queryForObject(
            "SELECT Return_Date FROM ISSUE_RECORD WHERE Issue_ID=?", LocalDate.class, issueId));
        assertEquals("Available", copyStatus(copy));
    }

    @Test
    void duplicateReservationAndQueuePositionAreEnforced() {
        int book = createBook("reservation-duplicate", GENERAL_BOOK_TYPE, "Issued");
        int first = reserve(book, memberA, LocalDate.now().minusDays(1));
        DataAccessException duplicate = assertThrows(DataAccessException.class,
            () -> reserve(book, memberA, LocalDate.now()));
        assertMessageContains(duplicate, "already has an active reservation");

        int second = reserve(book, memberB, LocalDate.now());
        assertEquals(1, jdbc.queryForObject(
            "SELECT Queue_Position FROM RESERVATION WHERE Reservation_ID=?", Integer.class, first));
        assertEquals(2, jdbc.queryForObject(
            "SELECT Queue_Position FROM RESERVATION WHERE Reservation_ID=?", Integer.class, second));
    }

    @Test
    void smtpDispatchMarksTheOutboxSentAfterLocalCapture() throws Exception {
        String recipient = jdbc.queryForObject(
            "SELECT Email FROM MEMBER_EMAIL WHERE Member_ID=? ORDER BY Email LIMIT 1",
            String.class, memberA);
        assertNotNull(recipient);
        List<Integer> existingPreference = jdbc.queryForList(
            "SELECT Email_Opt_In FROM MEMBER_NOTIFICATION_PREFERENCE WHERE Member_ID=?",
            Integer.class, memberA);
        Integer previousOptIn = existingPreference.isEmpty() ? null : existingPreference.get(0);
        jdbc.update(
            "INSERT INTO MEMBER_NOTIFICATION_PREFERENCE (Member_ID, Email_Opt_In) VALUES (?,1) " +
            "ON DUPLICATE KEY UPDATE Email_Opt_In=1", memberA);
        String eventKey = "IT_SMTP:" + System.nanoTime();

        try (SmtpCaptureServer smtp = new SmtpCaptureServer()) {
            JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
            mailSender.setHost("127.0.0.1");
            mailSender.setPort(smtp.port());
            mailSender.setUsername("library-it@example.com");
            mailSender.setPassword("integration-test-password");
            Properties mailProperties = mailSender.getJavaMailProperties();
            mailProperties.put("mail.smtp.auth", "false");
            mailProperties.put("mail.smtp.starttls.enable", "false");
            mailProperties.put("mail.smtp.starttls.required", "false");
            mailProperties.put("mail.smtp.connectiontimeout", "5000");
            mailProperties.put("mail.smtp.timeout", "5000");
            mailProperties.put("mail.smtp.writetimeout", "5000");
            LibraryNotificationService localNotifications = new LibraryNotificationService(
                jdbc, mailSender, new DataSourceTransactionManager(dataSource),
                "library-it@example.com", "integration-test-password",
                "library-it@example.com");

            jdbc.update(
                "INSERT INTO EMAIL_OUTBOX " +
                "(Member_ID, Event_Key, Recipient, Subject, Message) VALUES (?,?,?,?,?)",
                memberA, eventKey, recipient, "IT SMTP dispatch",
                "Hello from the MySQL integration test.");

            localNotifications.dispatchPendingEmails();

            assertEquals("Sent", jdbc.queryForObject(
                "SELECT Delivery_Status FROM EMAIL_OUTBOX WHERE Event_Key=?",
                String.class, eventKey));
            assertNotNull(jdbc.queryForObject(
                "SELECT Sent_At FROM EMAIL_OUTBOX WHERE Event_Key=?",
                LocalDateTime.class, eventKey));
            String captured = smtp.awaitMessage();
            assertTrue(captured.contains("Subject: IT SMTP dispatch"), captured);
            assertTrue(captured.contains(recipient), captured);
            assertTrue(captured.contains("Hello from the MySQL integration test."), captured);
        } finally {
            jdbc.update("DELETE FROM EMAIL_OUTBOX WHERE Event_Key=?", eventKey);
            if (previousOptIn == null) {
                jdbc.update(
                    "DELETE FROM MEMBER_NOTIFICATION_PREFERENCE WHERE Member_ID=?", memberA);
            } else {
                jdbc.update(
                    "UPDATE MEMBER_NOTIFICATION_PREFERENCE SET Email_Opt_In=? WHERE Member_ID=?",
                    previousOptIn, memberA);
            }
        }
    }

    @Test
    void simultaneousAllocationCreatesOnlyOneReadyHold() throws Exception {
        int book = createBook("concurrent-allocation", GENERAL_BOOK_TYPE, "Issued", "Issued");
        int copy = copiesOf(book).get(0);
        int first = reserve(book, memberA, LocalDate.now().minusDays(1));
        reserve(book, memberB, LocalDate.now());
        setCopyStatus(copy, "Available");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Void> allocate = () -> {
            start.await(10, TimeUnit.SECONDS);
            reservations.allocateAvailableCopy(copy);
            return null;
        };
        Future<Void> left = pool.submit(allocate);
        Future<Void> right = pool.submit(allocate);
        start.countDown();
        left.get(20, TimeUnit.SECONDS);
        right.get(20, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION_HOLD WHERE Copy_ID=? AND Hold_Status='Ready'",
            Integer.class, copy));
        assertEquals(first, readyHoldReservation(copy));
    }

    @Test
    void simultaneousRawIssueInsertsAllowOnlyOneOpenLoanPerCopy() throws Exception {
        int book = createBook("concurrent-issue", GENERAL_BOOK_TYPE, "Available");
        int copy = copiesOf(book).get(0);
        int issueOne = nextIssue.getAndIncrement();
        int issueTwo = nextIssue.getAndIncrement();
        CountDownLatch firstInserted = new CountDownLatch(1);
        List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Boolean> first = pool.submit(() -> rawIssue(
            issueOne, memberA, copy, firstInserted, true, errors));
        Future<Boolean> second = pool.submit(() -> rawIssue(
            issueTwo, memberB, copy, firstInserted, false, errors));
        boolean firstSucceeded = first.get(25, TimeUnit.SECONDS);
        boolean secondSucceeded = second.get(25, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertEquals(1, (firstSucceeded ? 1 : 0) + (secondSucceeded ? 1 : 0),
            "Expected one successful concurrent issue. Errors: " + errors);
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM ISSUE_RECORD WHERE Copy_ID=? AND Return_Date IS NULL",
            Integer.class, copy));
        assertEquals("Issued", copyStatus(copy));
    }

    private boolean rawIssue(
            int issueId,
            int memberId,
            int copyId,
            CountDownLatch firstInserted,
            boolean first,
            List<String> errors) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO ISSUE_RECORD " +
                        "(Issue_ID, Member_ID, Copy_ID, Employee_ID, Issue_Date, Due_Date, Return_Date) " +
                        "VALUES (?,?,?,?,CURDATE(),DATE_ADD(CURDATE(), INTERVAL 14 DAY),NULL)")) {
                    statement.setInt(1, issueId);
                    statement.setInt(2, memberId);
                    statement.setInt(3, copyId);
                    statement.setInt(4, employeeId);
                    statement.executeUpdate();
                }
                if (first) {
                    firstInserted.countDown();
                    Thread.sleep(750L);
                } else {
                    firstInserted.await(10, TimeUnit.SECONDS);
                }
                connection.commit();
                return true;
            } catch (Exception e) {
                connection.rollback();
                errors.add(e.getMessage());
                return false;
            }
        } catch (SQLException e) {
            errors.add(e.getMessage());
            return false;
        }
    }

    private int createBook(String label, int bookType, String... copyStatuses) {
        int bookId = nextBook.getAndIncrement();
        createdBooks.add(bookId);
        jdbc.update(
            "INSERT INTO BOOK (Book_ID, Title, Edition, Publisher, Price, Section_ID, Book_Type_ID) " +
            "VALUES (?,?,NULL,NULL,?,?,?)",
            bookId, "IT-FINAL-" + label + "-" + bookId, new BigDecimal("100.00"), 1, bookType);
        for (String status : copyStatuses) {
            int copyId = nextCopy.getAndIncrement();
            jdbc.update(
                "INSERT INTO COPY (Copy_ID, Book_ID, Acquisition_ID, Accession_Number, Shelf_Number, Status) " +
                "VALUES (?,?,NULL,?,?,?)",
                copyId, bookId, "IT-FINAL-" + copyId, "IT", status);
        }
        return bookId;
    }

    private List<Integer> copiesOf(int bookId) {
        return jdbc.queryForList(
            "SELECT Copy_ID FROM COPY WHERE Book_ID=? ORDER BY Copy_ID", Integer.class, bookId);
    }

    private int reserve(int bookId, int memberId, LocalDate date) {
        int id = nextReservation.getAndIncrement();
        jdbc.update(
            "INSERT INTO RESERVATION " +
            "(Reservation_ID, Member_ID, Book_ID, Reservation_Date, Queue_Position, Reservation_Status) " +
            "VALUES (?,?,?,?,1,'Active')",
            id, memberId, bookId, date);
        return id;
    }

    private void insertHold(int reservationId, int copyId) {
        jdbc.update(
            "INSERT INTO RESERVATION_HOLD (Reservation_ID, Copy_ID, Expires_At) VALUES (?,?,?)",
            reservationId, copyId, Timestamp.valueOf(LocalDateTime.now().plusDays(3)));
    }

    private int insertIssue(int copyId, int memberId, int loanDays) {
        int id = nextIssue.getAndIncrement();
        jdbc.update(
            "INSERT INTO ISSUE_RECORD " +
            "(Issue_ID, Member_ID, Copy_ID, Employee_ID, Issue_Date, Due_Date, Return_Date) " +
            "VALUES (?,?,?,?,CURDATE(),DATE_ADD(CURDATE(), INTERVAL ? DAY),NULL)",
            id, memberId, copyId, employeeId, loanDays);
        return id;
    }

    private void setCopyStatus(int copyId, String status) {
        jdbc.update("UPDATE COPY SET Status=? WHERE Copy_ID=?", status, copyId);
    }

    private String copyStatus(int copyId) {
        return jdbc.queryForObject("SELECT Status FROM COPY WHERE Copy_ID=?", String.class, copyId);
    }

    private String reservationStatus(int reservationId) {
        return jdbc.queryForObject(
            "SELECT Reservation_Status FROM RESERVATION WHERE Reservation_ID=?",
            String.class, reservationId);
    }

    private int readyHoldReservation(int copyId) {
        List<Integer> ids = jdbc.queryForList(
            "SELECT Reservation_ID FROM RESERVATION_HOLD WHERE Copy_ID=? AND Hold_Status='Ready'",
            Integer.class, copyId);
        assertEquals(1, ids.size(), "Expected exactly one ready hold for copy " + copyId);
        return ids.get(0);
    }

    private String holdStatusForReservation(int reservationId) {
        return jdbc.queryForObject(
            "SELECT Hold_Status FROM RESERVATION_HOLD WHERE Reservation_ID=? " +
            "ORDER BY Hold_ID DESC LIMIT 1", String.class, reservationId);
    }

    private void assertMessageContains(DataAccessException exception, String expected) {
        String message = exception.getMostSpecificCause().getMessage();
        assertNotNull(message);
        assertTrue(message.contains(expected), "Expected message to contain '" + expected + "': " + message);
    }

    private void cleanupStaleFixtures() {
        List<Integer> stale = jdbc.queryForList(
            "SELECT Book_ID FROM BOOK WHERE Title LIKE 'IT-FINAL-%'", Integer.class);
        for (int bookId : stale) {
            cleanupBook(bookId);
        }
    }

    private void cleanupBook(int bookId) {
        List<Integer> reservationIds = jdbc.queryForList(
            "SELECT Reservation_ID FROM RESERVATION WHERE Book_ID=?", Integer.class, bookId);
        for (int reservationId : reservationIds) {
            jdbc.update("DELETE FROM LIBRARY_NOTIFICATION WHERE Event_Key LIKE CONCAT('RESERVATION%', ?)",
                ":" + reservationId);
            jdbc.update("DELETE FROM EMAIL_OUTBOX WHERE Event_Key LIKE CONCAT('RESERVATION%', ?)",
                ":" + reservationId);
        }
        jdbc.update(
            "DELETE FROM RESERVATION_HOLD WHERE Copy_ID IN " +
            "(SELECT Copy_ID FROM COPY WHERE Book_ID=?)", bookId);
        jdbc.update(
            "DELETE FROM RESERVATION_HOLD WHERE Reservation_ID IN " +
            "(SELECT Reservation_ID FROM RESERVATION WHERE Book_ID=?)", bookId);
        List<Integer> issueIds = jdbc.queryForList(
            "SELECT IR.Issue_ID FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
            "WHERE C.Book_ID=?", Integer.class, bookId);
        if (!issueIds.isEmpty()) {
            String placeholders = placeholders(issueIds.size());
            Object[] args = issueIds.toArray();
            jdbc.update("DELETE FROM FINE WHERE Issue_ID IN (" + placeholders + ")", args);
            jdbc.update("DELETE FROM ISSUE_RECORD WHERE Issue_ID IN (" + placeholders + ")", args);
        }
        jdbc.update("DELETE FROM RESERVATION WHERE Book_ID=?", bookId);
        jdbc.update("DELETE FROM COPY WHERE Book_ID=?", bookId);
        jdbc.update("DELETE FROM BOOK_AUTHOR WHERE Book_ID=?", bookId);
        jdbc.update("DELETE FROM BOOK WHERE Book_ID=?", bookId);
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private static final class SmtpCaptureServer implements AutoCloseable {
        private final ServerSocket server;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final Future<String> message;

        private SmtpCaptureServer() throws IOException {
            server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
            message = executor.submit(this::serveOne);
        }

        private int port() {
            return server.getLocalPort();
        }

        private String awaitMessage() throws Exception {
            return message.get(10, TimeUnit.SECONDS);
        }

        private String serveOne() throws IOException {
            try (Socket socket = server.accept();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.UTF_8));
                    Writer writer = new OutputStreamWriter(
                        socket.getOutputStream(), StandardCharsets.UTF_8)) {
                reply(writer, "220 localhost ESMTP integration-test");
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("EHLO")) {
                        reply(writer, "250-localhost");
                        reply(writer, "250-SIZE 10485760");
                        reply(writer, "250 OK");
                    } else if (line.startsWith("HELO")
                            || line.startsWith("MAIL FROM")
                            || line.startsWith("RCPT TO")
                            || line.equals("RSET")
                            || line.equals("NOOP")) {
                        reply(writer, "250 OK");
                    } else if (line.equals("DATA")) {
                        reply(writer, "354 End data with <CR><LF>.<CR><LF>");
                        while ((line = reader.readLine()) != null && !line.equals(".")) {
                            data.append(line).append("\r\n");
                        }
                        reply(writer, "250 OK");
                    } else if (line.equals("QUIT")) {
                        reply(writer, "221 Bye");
                        break;
                    } else {
                        reply(writer, "250 OK");
                    }
                }
                return data.toString();
            } finally {
                server.close();
                executor.shutdownNow();
            }
        }

        private static void reply(Writer writer, String line) throws IOException {
            writer.write(line + "\r\n");
            writer.flush();
        }

        @Override
        public void close() throws Exception {
            server.close();
            executor.shutdownNow();
        }
    }
}
