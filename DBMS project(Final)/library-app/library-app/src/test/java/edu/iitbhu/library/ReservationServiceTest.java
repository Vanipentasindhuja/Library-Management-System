package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class ReservationServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final LibraryNotificationService notifications = mock(LibraryNotificationService.class);
    private final ReservationService service =
        new ReservationService(jdbc, transactionManager, notifications);

    @BeforeEach
    void setUpTransaction() {
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void availableCopyIsHeldForNextEligibleMemberForTwoDays() {
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT Book_ID FROM COPY"), eq(44)))
            .thenReturn(Map.of("Book_ID", 12));
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"), eq(Integer.class), eq(12)))
            .thenReturn(12);
        when(jdbc.queryForMap(contains("SELECT Book_ID, Status FROM COPY"), eq(44)))
            .thenReturn(Map.of("Book_ID", 12, "Status", "Available"));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM RESERVATION_HOLD"), eq(Integer.class), eq(44)))
            .thenReturn(0);
        when(jdbc.queryForObject(contains("SELECT Title FROM BOOK"), eq(String.class), eq(12)))
            .thenReturn("Distributed Systems");
        when(jdbc.queryForList(contains("SELECT R.Reservation_ID, R.Member_ID FROM RESERVATION R"),
                any(Object[].class)))
            .thenReturn(List.of(Map.of("Reservation_ID", 7)));
        when(jdbc.queryForList(contains("SELECT Member_ID FROM RESERVATION WHERE"), any(Object[].class)))
            .thenReturn(List.of(Map.of("Member_ID", 23)));

        service.allocateAvailableCopy(44);

        verify(jdbc).queryForList(contains(
            "JOIN MEMBER M ON M.Member_ID=R.Member_ID WHERE R.Book_ID=? AND R.Reservation_Status='Active' "
                + "AND M.Borrowing_Status='Active'"), any(Object[].class));
        verify(jdbc).update(contains("INTERVAL 2 DAY"), any(Object[].class));
        verify(notifications).queueMemberNotification(
            eq(23), eq("RESERVATION_READY:7"), eq("RESERVATION_READY"),
            eq("Reserved copy ready: Distributed Systems"),
            eq("The book \"Distributed Systems\" is ready for pickup. Collect it within two calendar days."));
    }

    @Test
    void readyHoldMustBelongToAnActiveReservationAndNotBeExpired() {
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM RESERVATION_HOLD H"), eq(Integer.class), eq(44)))
            .thenReturn(1);

        org.junit.jupiter.api.Assertions.assertTrue(service.hasReadyHoldForCopy(44));

        verify(jdbc).queryForObject(
            contains("H.Expires_At>CURRENT_TIMESTAMP AND R.Reservation_Status='Active'"),
            eq(Integer.class), eq(44));
    }

    @Test
    void cancellingReservationCompactsRemainingQueuePositions() {
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("SELECT Book_ID FROM RESERVATION WHERE"), any(Object[].class)))
            .thenReturn(List.of(Map.of("Book_ID", 12)));
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"), eq(Integer.class), eq(12)))
            .thenReturn(12);
        when(jdbc.queryForList(contains("SELECT Reservation_ID, Book_ID FROM RESERVATION"), any(Object[].class)))
            .thenReturn(List.of(Map.of("Reservation_ID", 5, "Book_ID", 12)));
        when(jdbc.queryForList(contains("SELECT Reservation_ID FROM RESERVATION WHERE Book_ID=?"),
                any(Object[].class)))
            .thenReturn(List.of(Map.of("Reservation_ID", 7), Map.of("Reservation_ID", 9)));

        service.cancelReservation(5, 23);

        verify(jdbc).update(
            contains("UPDATE RESERVATION SET Queue_Position=?"),
            eq(1), eq(7));
        verify(jdbc).update(
            contains("UPDATE RESERVATION SET Queue_Position=?"),
            eq(2), eq(9));
    }

    @Test
    void issuingReservedCopyMarksReservationFulfilledAndHoldCollected() {
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("SELECT H.Hold_ID"), any(Object[].class)))
            .thenReturn(List.of(Map.of(
                "Hold_ID", 5, "Reservation_ID", 7, "Member_ID", 23, "Book_ID", 12)));
        when(jdbc.update(any(String.class), any(Object[].class))).thenReturn(1);

        service.completePickupIfHeld(23, 44, 81);

        verify(jdbc).update(
            contains("UPDATE RESERVATION SET Reservation_Status='Fulfilled'"),
            any(Object[].class));
        verify(jdbc).update(
            contains("UPDATE RESERVATION_HOLD SET Hold_Status='Collected'"),
            any(Object[].class));
    }

    @Test
    void issuingAReservedBookWithoutAnAllocatedHoldStillFulfillsTheReservation() {
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("SELECT H.Hold_ID"), any(Object[].class)))
            .thenReturn(List.of());
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM COPY"), eq(Integer.class), eq(44)))
            .thenReturn(12);
        when(jdbc.queryForList(contains("SELECT R.Reservation_ID, R.Member_ID FROM RESERVATION R"),
                any(Object[].class)))
            .thenReturn(List.of(Map.of("Reservation_ID", 7, "Member_ID", 23)));
        when(jdbc.update(any(String.class), any(Object[].class))).thenReturn(1);

        service.completePickupIfHeld(23, 44, 81);

        verify(jdbc).update(
            contains("UPDATE RESERVATION SET Reservation_Status='Fulfilled'"),
            any(Object[].class));
    }
}
