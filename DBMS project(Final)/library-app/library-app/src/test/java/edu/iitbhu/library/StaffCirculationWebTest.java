package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

@WebMvcTest(StaffController.class)
@Import({WebConfig.class, AuthInterceptor.class})
class StaffCirculationWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private ReservationService reservationService;

    @BeforeEach
    void setUpTransactions() {
        when(transactionManager.getTransaction(any()))
            .thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void returnCommitsBeforeAllocatingReservationHold() throws Exception {
        stubReturnLookups();

        mockMvc.perform(post("/staff/return")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("msg", "Issue 10 returned on time. No fine."));

        InOrder order = inOrder(transactionManager, reservationService);
        order.verify(transactionManager).commit(any());
        order.verify(reservationService).allocateAvailableCopy(44);
        verify(jdbc).update(contains("UPDATE ISSUE_RECORD SET Return_Date"), any(Object[].class));
    }

    @Test
    void returnIsNotRolledBackWhenHoldAllocationFails() throws Exception {
        stubReturnLookups();
        doThrow(new DataAccessResourceFailureException("hold allocation failed"))
            .when(reservationService).allocateAvailableCopy(44);

        mockMvc.perform(post("/staff/return")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("msg", "Issue 10 returned on time. No fine."))
            .andExpect(flash().attribute("err",
                "The book was returned, but no reservation hold could be created. Check migrations and retry."));

        verify(jdbc).update(contains("UPDATE ISSUE_RECORD SET Return_Date"), any(Object[].class));
    }

    @Test
    void issueRejectsHeldCopyBeforeInsertingIssueRecord() throws Exception {
        stubIssueLookups();
        doThrow(new IllegalArgumentException("This copy is held for another member's reservation."))
            .when(reservationService).validatePickupMember(12, 44);

        mockMvc.perform(post("/staff/issue")
                .param("memberId", "12")
                .param("copyId", "44")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/issue"))
            .andExpect(flash().attribute("err", "This copy is held for another member's reservation."));

        verify(jdbc, never()).update(contains("INSERT INTO ISSUE_RECORD"), any(Object[].class));
    }

    @Test
    void renewalExtendsDueDateAndRecordsExactlyOneRenewal() throws Exception {
        LocalDate dueDate = LocalDate.now().plusDays(3);
        stubRenewalLookups(dueDate, 0);
        when(jdbc.update(contains("UPDATE ISSUE_RECORD SET Due_Date"), any(Object[].class))).thenReturn(1);
        when(jdbc.update(contains("INSERT INTO ISSUE_RENEWAL"), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/staff/renew")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("msg",
                "Issue 10 renewed once. New due date: " + dueDate.plusDays(14) + "."));

        verify(jdbc).update(contains("INSERT INTO ISSUE_RENEWAL"), any(Object[].class));
    }

    @Test
    void renewalIsRejectedWhenBookHasActiveReservation() throws Exception {
        LocalDate dueDate = LocalDate.now().plusDays(3);
        stubRenewalLookups(dueDate, 0);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM RESERVATION"),
                eq(Integer.class), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/staff/renew")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("err",
                "This book has an active reservation and cannot be renewed."));

        verify(jdbc, never()).update(contains("UPDATE ISSUE_RECORD SET Due_Date"), any(Object[].class));
    }

    @Test
    void lostIsRejectedWhenCopyHasActiveHold() throws Exception {
        stubLostLookups();
        when(reservationService.hasReadyHoldForCopy(44)).thenReturn(true);

        mockMvc.perform(post("/staff/lost")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("err",
                "A reservation hold exists for this copy; release the hold before declaring it lost."));

        verify(jdbc, never()).update(contains("UPDATE COPY SET Status='Lost'"), any(Object[].class));
    }

    @Test
    void lostClosesLoanAndReportsFee() throws Exception {
        stubLostLookups();
        when(reservationService.hasReadyHoldForCopy(44)).thenReturn(false);
        when(jdbc.update(contains("UPDATE COPY SET Status='Lost'"), any(Object[].class))).thenReturn(1);
        when(jdbc.update(contains("UPDATE ISSUE_RECORD SET Return_Date"), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT Fine_Amount FROM FINE"), eq(BigDecimal.class), any(Object[].class)))
            .thenReturn(new BigDecimal("550.00"));

        mockMvc.perform(post("/staff/lost")
                .param("issueId", "10")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/return"))
            .andExpect(flash().attribute("msg",
                "Issue 10 declared lost. Lost-book fee: Rs 550.00"));

        verify(jdbc).update(contains("UPDATE COPY SET Status='Lost'"), any(Object[].class));
        verify(jdbc).update(contains("UPDATE ISSUE_RECORD SET Return_Date"), any(Object[].class));
    }

    private void stubReturnLookups() {
        when(jdbc.queryForObject(contains("SELECT Copy_ID FROM ISSUE_RECORD"),
                eq(Integer.class), any(Object[].class))).thenReturn(44);
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM COPY"),
                eq(Integer.class), any(Object[].class))).thenReturn(900);
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"),
                eq(Integer.class), any(Object[].class))).thenReturn(900);
        when(jdbc.queryForObject(contains("SELECT Copy_ID FROM COPY"),
                eq(Integer.class), any(Object[].class))).thenReturn(44);
        when(jdbc.queryForObject(contains("SELECT Issue_ID FROM ISSUE_RECORD"),
                eq(Integer.class), any(Object[].class))).thenReturn(10);
        when(jdbc.update(contains("UPDATE ISSUE_RECORD SET Return_Date"), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForList(contains("FROM FINE"), any(Object[].class)))
            .thenReturn(List.of());
    }

    private void stubIssueLookups() {
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"),
                eq(Integer.class), any(Object[].class))).thenReturn(900);
        when(jdbc.queryForObject(contains("SELECT Member_ID FROM MEMBER"),
                eq(Integer.class), any(Object[].class))).thenReturn(12);
        when(jdbc.queryForObject(contains("GET_LOCK"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("RELEASE_LOCK"), eq(Integer.class))).thenReturn(1);
        when(jdbc.queryForObject(contains("MAX(Issue_ID)"), eq(Integer.class))).thenReturn(81);
        when(jdbc.queryForMap(contains("SELECT Book_ID FROM COPY"), any(Object[].class)))
            .thenReturn(Map.of("Book_ID", 900));
        when(jdbc.queryForMap(contains("SELECT Copy_ID, Status"), any(Object[].class)))
            .thenReturn(Map.of("Copy_ID", 44, "Status", "Available"));
        when(jdbc.queryForMap(contains("FROM MEMBER M"), any(Object[].class)))
            .thenReturn(Map.of("Loan_Period", 14, "Category_Name", "Student", "Type_Name", "Textbook"));
    }

    private void stubRenewalLookups(LocalDate dueDate, int renewalCount) {
        when(jdbc.queryForObject(contains("information_schema.tables"),
                eq(Integer.class), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT C.Book_ID, C.Copy_ID"), any(Object[].class)))
            .thenReturn(Map.of("Book_ID", 900, "Copy_ID", 44));
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"),
                eq(Integer.class), any(Object[].class))).thenReturn(900);
        when(jdbc.queryForObject(contains("SELECT Copy_ID FROM COPY"),
                eq(Integer.class), any(Object[].class))).thenReturn(44);
        when(jdbc.queryForObject(contains("SELECT Issue_ID FROM ISSUE_RECORD"),
                eq(Integer.class), any(Object[].class))).thenReturn(10);
        Map<String, Object> loan = new java.util.HashMap<>();
        loan.put("Due_Date", Date.valueOf(dueDate));
        loan.put("Return_Date", null);
        loan.put("Copy_ID", 44);
        loan.put("Copy_Status", "Issued");
        loan.put("Book_ID", 900);
        loan.put("Type_Name", "Textbook");
        loan.put("Loan_Period", 14);
        when(jdbc.queryForMap(contains("SELECT IR.Due_Date"), any(Object[].class)))
            .thenReturn(loan);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM ISSUE_RENEWAL"),
                eq(Integer.class), any(Object[].class))).thenReturn(renewalCount);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM RESERVATION"),
                eq(Integer.class), any(Object[].class))).thenReturn(0);
    }

    private void stubLostLookups() {
        when(jdbc.queryForMap(contains("SELECT IR.Copy_ID, C.Book_ID"), any(Object[].class)))
            .thenReturn(Map.of("Copy_ID", 44, "Book_ID", 900));
        when(jdbc.queryForObject(contains("SELECT Book_ID FROM BOOK"),
                eq(Integer.class), any(Object[].class))).thenReturn(900);
        when(jdbc.queryForObject(contains("SELECT Copy_ID FROM COPY"),
                eq(Integer.class), any(Object[].class))).thenReturn(44);
        when(jdbc.queryForObject(contains("SELECT Issue_ID FROM ISSUE_RECORD"),
                eq(Integer.class), any(Object[].class))).thenReturn(10);
        when(jdbc.queryForMap(contains("SELECT IR.Copy_ID, C.Status"), any(Object[].class)))
            .thenReturn(Map.of("Copy_ID", 44, "Status", "Issued"));
    }
}
