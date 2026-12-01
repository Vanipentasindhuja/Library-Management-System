package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.mockito.Mockito;
import org.junit.jupiter.api.BeforeEach;

@WebMvcTest(StaffController.class)
@Import({WebConfig.class, AuthInterceptor.class})
class StaffIssueWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private ReservationService reservationService;

    @BeforeEach
    void setUpTransactionalIssueMocks() {
        when(transactionManager.getTransaction(any()))
            .thenReturn(Mockito.mock(TransactionStatus.class));
        when(jdbc.queryForObject(contains("FROM MEMBER WHERE"), eq(Integer.class), any(Object[].class)))
            .thenReturn(12);
        when(jdbc.queryForObject(contains("FROM COPY WHERE"), eq(Integer.class), any(Object[].class)))
            .thenReturn(44);
        when(jdbc.queryForObject(contains("GET_LOCK"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("RELEASE_LOCK"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT Copy_ID, Status"), any(Object[].class)))
            .thenReturn(Map.of("Copy_ID", 44, "Status", "Available"));
        when(jdbc.queryForMap(contains("SELECT Book_ID FROM COPY"), any(Object[].class)))
            .thenReturn(Map.of("Book_ID", 900));
    }

    @Test
    void referenceBooksCannotBeIssuedToNonFacultyMembers() throws Exception {
        when(jdbc.queryForMap(contains("FROM MEMBER M"), any(Object[].class)))
            .thenReturn(Map.of("Loan_Period", 14, "Category_Name", "Student", "Type_Name", "Reference"));

        mockMvc.perform(post("/staff/issue")
                .param("memberId", "12")
                .param("copyId", "44")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/issue"))
            .andExpect(flash().attribute("err",
                "Cannot issue: Reference books are reserved for faculty members."));

        verify(jdbc, never()).update(anyString(), any(Object[].class));
        assertTrue(Mockito.mockingDetails(jdbc).getInvocations().stream()
            .noneMatch(invocation -> invocation.getMethod().getName().equals("queryForObject")
                && invocation.getArgument(0, String.class).contains("MAX(Issue_ID)")));
    }

    @Test
    void facultyReferenceLoanUsesNextCalendarDayDueDate() throws Exception {
        when(jdbc.queryForMap(contains("FROM MEMBER M"), any(Object[].class)))
            .thenReturn(Map.of("Loan_Period", 30, "Category_Name", "Faculty", "Type_Name", "Reference"));
        when(jdbc.queryForObject(contains("MAX(Issue_ID)"), eq(Integer.class))).thenReturn(81);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/staff/issue")
                .param("memberId", "12")
                .param("copyId", "44")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/issue"))
            .andExpect(flash().attribute("msg", "Book issued successfully. Issue ID = 81"));

        var update = Mockito.mockingDetails(jdbc).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("update"))
            .findFirst()
            .orElseThrow();
        assertTrue(update.getArgument(0, String.class).contains("DATE_ADD(CURDATE(), INTERVAL ? DAY)"));
        assertEquals(1, update.getArgument(5, Integer.class));
    }

    @Test
    void nonReferenceLoanRetainsMemberCategoryLoanPeriod() throws Exception {
        when(jdbc.queryForMap(contains("FROM MEMBER M"), any(Object[].class)))
            .thenReturn(Map.of("Loan_Period", 14, "Category_Name", "Student", "Type_Name", "Textbook"));
        when(jdbc.queryForObject(contains("MAX(Issue_ID)"), eq(Integer.class))).thenReturn(82);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/staff/issue")
                .param("memberId", "12")
                .param("copyId", "44")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("msg", "Book issued successfully. Issue ID = 82"));

        var update = Mockito.mockingDetails(jdbc).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("update"))
            .findFirst()
            .orElseThrow();
        assertEquals(14, update.getArgument(5, Integer.class));
    }

    @Test
    void issuePageSearchesRecordsByIssueMemberOrBook() throws Exception {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(java.util.List.of());

        mockMvc.perform(get("/staff/issue").param("q", "978").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.view()
                .name("staff/issue"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.containsString("Search issue records")));

        var search = Mockito.mockingDetails(jdbc).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("queryForList"))
            .map(invocation -> invocation.getArgument(0, String.class))
            .filter(sql -> sql.contains("CAST(IR.Issue_ID AS CHAR)"))
            .findFirst()
            .orElseThrow();
        assertTrue(search.contains("B.Title LIKE ?"));
    }

    @Test
    void successfulIssueCompletesTheMemberReservation() throws Exception {
        when(jdbc.queryForMap(contains("FROM MEMBER M"), any(Object[].class)))
            .thenReturn(Map.of("Loan_Period", 14, "Category_Name", "Student", "Type_Name", "Textbook"));
        when(jdbc.queryForObject(contains("MAX(Issue_ID)"), eq(Integer.class))).thenReturn(83);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        mockMvc.perform(post("/staff/issue")
                .param("memberId", "12")
                .param("copyId", "44")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("employeeId", 7))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/issue"));

        verify(reservationService).completePickupIfHeld(12, 44, 83);
    }
}
