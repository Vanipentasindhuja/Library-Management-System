package edu.iitbhu.library;

import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class ReservationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReservationService.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final LibraryNotificationService notifications;

    public ReservationService(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            LibraryNotificationService notifications) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.notifications = notifications;
    }

    public boolean isSchemaAvailable() {
        Integer tables = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() " +
            "AND table_name='RESERVATION_HOLD'",
            Integer.class);
        return tables != null && tables > 0;
    }

    public boolean hasReadyHoldForCopy(int copyId) {
        if (!isSchemaAvailable()) {
            return false;
        }
        Integer holds = jdbc.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION_HOLD H " +
            "JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
            "WHERE H.Copy_ID=? AND H.Hold_Status='Ready' " +
            "AND H.Expires_At>CURRENT_TIMESTAMP AND R.Reservation_Status='Active'",
            Integer.class, copyId);
        return holds != null && holds > 0;
    }

    @Scheduled(fixedDelayString = "${library.reservations.expiry-check-delay-ms:60000}")
    public void processExpiredHolds() {
        if (!isSchemaAvailable()) {
            return;
        }
        try {
          transactions.executeWithoutResult(status -> {
            List<Map<String, Object>> expired = jdbc.queryForList(
                "SELECT H.Hold_ID, H.Reservation_ID, H.Copy_ID, R.Book_ID " +
                "FROM RESERVATION_HOLD H JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
                "WHERE H.Hold_Status='Ready' AND H.Expires_At<=CURRENT_TIMESTAMP " +
                "ORDER BY H.Expires_At, H.Hold_ID");
            for (Map<String, Object> hold : expired) {
                int reservationId = ((Number) hold.get("Reservation_ID")).intValue();
                int copyId = ((Number) hold.get("Copy_ID")).intValue();
                int bookId = ((Number) hold.get("Book_ID")).intValue();
                jdbc.queryForObject("SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject("SELECT Copy_ID FROM COPY WHERE Copy_ID=? FOR UPDATE", Integer.class, copyId);
                List<Map<String, Object>> current = jdbc.queryForList(
                    "SELECT Hold_ID FROM RESERVATION_HOLD WHERE Hold_ID=? AND Hold_Status='Ready' " +
                    "AND Expires_At<=CURRENT_TIMESTAMP FOR UPDATE",
                    hold.get("Hold_ID"));
                if (current.isEmpty()) {
                    continue;
                }
                int changed = jdbc.update(
                    "UPDATE RESERVATION_HOLD SET Hold_Status='Expired' " +
                    "WHERE Hold_ID=? AND Hold_Status='Ready'",
                    hold.get("Hold_ID"));
                if (changed == 1) {
                    jdbc.update(
                        "UPDATE RESERVATION SET Reservation_Status='Cancelled' " +
                        "WHERE Reservation_ID=? AND Reservation_Status='Active'",
                        reservationId);
                    recalculateQueuePositions(bookId);
                    notifyMember(reservationId, "RESERVATION_EXPIRED",
                        "Reservation expired", "The two-day pickup period expired. Your reservation was closed.");
                    allocateNext(copyId, bookId);
                }
            }
          });
        } catch (DataAccessException e) {
            LOGGER.error("Reservation expiry processing failed; it will be retried on the next scheduled check.");
        }
    }

    public void allocateAvailableCopy(int copyId) {
        if (!isSchemaAvailable()) {
            return;
        }
        transactions.executeWithoutResult(status -> {
            Map<String, Object> identity = jdbc.queryForMap(
                "SELECT Book_ID FROM COPY WHERE Copy_ID=?", copyId);
            int bookId = ((Number) identity.get("Book_ID")).intValue();
            jdbc.queryForObject("SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
            Map<String, Object> copy = jdbc.queryForMap(
                "SELECT Book_ID, Status FROM COPY WHERE Copy_ID=? FOR UPDATE", copyId);
            if (!"Available".equals(copy.get("Status"))) {
                return;
            }
            allocateNext(copyId, bookId);
        });
    }

    public void cancelReservation(int reservationId, int memberId) {
        if (!isSchemaAvailable()) {
            throw new IllegalStateException("Reservation management is not enabled in this database migration.");
        }
        transactions.executeWithoutResult(status -> {
            List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT Book_ID FROM RESERVATION WHERE Reservation_ID=? AND Member_ID=?",
                reservationId, memberId);
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("No active reservation was found for this account.");
            }
            int bookId = ((Number) rows.get(0).get("Book_ID")).intValue();
            jdbc.queryForObject("SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
            jdbc.queryForList(
                "SELECT Copy_ID FROM COPY WHERE Book_ID=? ORDER BY Copy_ID FOR UPDATE", bookId);
            rows = jdbc.queryForList(
                "SELECT Reservation_ID, Book_ID FROM RESERVATION " +
                "WHERE Reservation_ID=? AND Member_ID=? AND Reservation_Status='Active' FOR UPDATE",
                reservationId, memberId);
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("No active reservation was found for this account.");
            }
            jdbc.update(
                "UPDATE RESERVATION SET Reservation_Status='Cancelled' WHERE Reservation_ID=?",
                reservationId);
            recalculateQueuePositions(bookId);
            List<Map<String, Object>> holds = jdbc.queryForList(
                "SELECT Hold_ID, Copy_ID FROM RESERVATION_HOLD " +
                "WHERE Reservation_ID=? AND Hold_Status='Ready' FOR UPDATE", reservationId);
            for (Map<String, Object> hold : holds) {
                jdbc.update(
                    "UPDATE RESERVATION_HOLD SET Hold_Status='Cancelled' WHERE Hold_ID=?",
                    hold.get("Hold_ID"));
                allocateNext(((Number) hold.get("Copy_ID")).intValue(), bookId);
            }
        });
    }

    public void completePickupIfHeld(int memberId, int copyId, int issueId) {
        if (!isSchemaAvailable()) {
            return;
        }
        List<Map<String, Object>> holds = jdbc.queryForList(
            "SELECT H.Hold_ID, H.Reservation_ID, R.Member_ID, R.Book_ID " +
            "FROM RESERVATION_HOLD H JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
            "WHERE H.Copy_ID=? AND H.Hold_Status='Ready' AND H.Expires_At>CURRENT_TIMESTAMP " +
            "AND R.Reservation_Status='Active' FOR UPDATE",
            copyId);
        if (holds.isEmpty()) {
            Integer bookId = jdbc.queryForObject(
                "SELECT Book_ID FROM COPY WHERE Copy_ID=?", Integer.class, copyId);
            List<Map<String, Object>> next = findNextEligibleReservation(bookId);
            if (next.isEmpty()) {
                return;
            }
            Map<String, Object> reservation = next.get(0);
            if (((Number) reservation.get("Member_ID")).intValue() != memberId) {
                throw new IllegalArgumentException("This book is reserved for another member.");
            }
            int changed = jdbc.update(
                "UPDATE RESERVATION SET Reservation_Status='Fulfilled' " +
                "WHERE Reservation_ID=? AND Reservation_Status='Active'",
                reservation.get("Reservation_ID"));
            if (changed != 1) {
                throw new IllegalStateException("The reservation could not be marked fulfilled.");
            }
            recalculateQueuePositions(bookId);
            return;
        }
        Map<String, Object> hold = holds.get(0);
        if (((Number) hold.get("Member_ID")).intValue() != memberId) {
            throw new IllegalArgumentException("This copy is held for another member's reservation.");
        }
        int reservationId = ((Number) hold.get("Reservation_ID")).intValue();
        int reservationUpdated = jdbc.update(
            "UPDATE RESERVATION SET Reservation_Status='Fulfilled' " +
            "WHERE Reservation_ID=? AND Reservation_Status='Active'", reservationId);
        int holdUpdated = jdbc.update(
            "UPDATE RESERVATION_HOLD SET Hold_Status='Collected', Collected_At=CURRENT_TIMESTAMP " +
            "WHERE Hold_ID=? AND Hold_Status='Ready'", hold.get("Hold_ID"));
        if (reservationUpdated != 1 || holdUpdated != 1) {
            throw new IllegalStateException("The reservation pickup could not be completed.");
        }
        recalculateQueuePositions(((Number) hold.get("Book_ID")).intValue());
    }

    public void validatePickupMember(int memberId, int copyId) {
        if (!isSchemaAvailable()) {
            return;
        }
        List<Map<String, Object>> holds = jdbc.queryForList(
            "SELECT R.Member_ID FROM RESERVATION_HOLD H " +
            "JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
            "WHERE H.Copy_ID=? AND H.Hold_Status='Ready' AND H.Expires_At>CURRENT_TIMESTAMP " +
            "AND R.Reservation_Status='Active' FOR UPDATE",
            copyId);
        if (!holds.isEmpty() && ((Number) holds.get(0).get("Member_ID")).intValue() != memberId) {
            throw new IllegalArgumentException("This copy is held for another member's reservation.");
        }
        if (holds.isEmpty()) {
            Integer bookId = jdbc.queryForObject(
                "SELECT Book_ID FROM COPY WHERE Copy_ID=?", Integer.class, copyId);
            List<Map<String, Object>> next = findNextEligibleReservation(bookId);
            if (!next.isEmpty()
                    && ((Number) next.get(0).get("Member_ID")).intValue() != memberId) {
                throw new IllegalArgumentException("This book is reserved for another member.");
            }
        }
    }

    private void allocateNext(int copyId, int bookId) {
        Integer activeHold = jdbc.queryForObject(
            "SELECT COUNT(*) FROM RESERVATION_HOLD " +
            "WHERE Copy_ID=? AND Hold_Status='Ready' AND Expires_At>CURRENT_TIMESTAMP",
            Integer.class, copyId);
        if (activeHold != null && activeHold > 0) {
            return;
        }
        List<Map<String, Object>> next = findNextEligibleReservation(bookId);
        if (next.isEmpty()) {
            return;
        }
        int reservationId = ((Number) next.get(0).get("Reservation_ID")).intValue();
        jdbc.update(
            "INSERT INTO RESERVATION_HOLD (Reservation_ID, Copy_ID, Expires_At) " +
            "VALUES (?,?,DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 2 DAY))",
            reservationId, copyId);
        String title = jdbc.queryForObject(
            "SELECT Title FROM BOOK WHERE Book_ID=?", String.class, bookId);
        notifyMember(reservationId, "RESERVATION_READY",
            "Reserved copy ready: " + title,
            "The book \"" + title + "\" is ready for pickup. Collect it within two calendar days.");
    }

    private List<Map<String, Object>> findNextEligibleReservation(int bookId) {
        return jdbc.queryForList(
            "SELECT R.Reservation_ID, R.Member_ID FROM RESERVATION R " +
            "JOIN MEMBER M ON M.Member_ID=R.Member_ID " +
            "WHERE R.Book_ID=? AND R.Reservation_Status='Active' " +
            "AND M.Borrowing_Status='Active' " +
            "AND NOT EXISTS (SELECT 1 FROM RESERVATION_HOLD H " +
            " WHERE H.Reservation_ID=R.Reservation_ID AND H.Hold_Status='Ready' " +
            " AND H.Expires_At>CURRENT_TIMESTAMP) " +
            "ORDER BY R.Reservation_Date, R.Queue_Position, R.Reservation_ID LIMIT 1 FOR UPDATE",
            bookId);
    }

    private void recalculateQueuePositions(int bookId) {
        List<Map<String, Object>> activeReservations = jdbc.queryForList(
            "SELECT Reservation_ID FROM RESERVATION " +
            "WHERE Book_ID=? AND Reservation_Status='Active' " +
            "ORDER BY Reservation_Date, Queue_Position, Reservation_ID FOR UPDATE",
            bookId);
        for (int i = 0; i < activeReservations.size(); i++) {
            jdbc.update(
                "UPDATE RESERVATION SET Queue_Position=? " +
                "WHERE Reservation_ID=? AND Reservation_Status='Active'",
                i + 1, activeReservations.get(i).get("Reservation_ID"));
        }
    }

    private void notifyMember(int reservationId, String type, String subject, String message) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT Member_ID FROM RESERVATION WHERE Reservation_ID=?", reservationId);
        if (rows.isEmpty()) {
            return;
        }
        int memberId = ((Number) rows.get(0).get("Member_ID")).intValue();
        notifications.queueMemberNotification(
            memberId, type + ":" + reservationId, type, subject, message);
    }
}
