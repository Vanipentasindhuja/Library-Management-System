package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest({LoginController.class, StaffController.class, StudentController.class,
    StaffMembersController.class, StaffInventoryController.class, StudentNotificationController.class})
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class PortalPageRenderingWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private FinePaymentService finePaymentService;

    @MockitoBean
    private ReservationService reservationService;

    @Test
    void loginAndAllExistingStaffAndStudentPagesRenderWithEmptyResults() throws Exception {
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Object.class), any(Object[].class)))
            .thenReturn(BigDecimal.ZERO);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(java.util.Map.ofEntries(
            java.util.Map.entry("Total_Book_Titles", 0), java.util.Map.entry("Total_Copies", 0),
            java.util.Map.entry("Available_Copies", 0), java.util.Map.entry("Issued_Copies", 0),
            java.util.Map.entry("Lost_Copies", 0), java.util.Map.entry("Active_Loans", 0),
            java.util.Map.entry("Overdue_Loans", 0), java.util.Map.entry("Active_Reservations", 0),
            java.util.Map.entry("Outstanding_Fines", BigDecimal.ZERO),
            java.util.Map.entry("Paid_Fine_Count", 0), java.util.Map.entry("Paid_Fine_Amount", BigDecimal.ZERO),
            java.util.Map.entry("Unpaid_Fines", BigDecimal.ZERO)));
        when(finePaymentService.isPaymentSchemaAvailable()).thenReturn(false);

        mockMvc.perform(get("/login"))
            .andExpect(status().isOk())
            .andExpect(view().name("login"));

        mockMvc.perform(get("/staff/issue").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/issue"));
        mockMvc.perform(get("/staff/return").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/return"));

        mockMvc.perform(get("/student/books").sessionAttr("role", "student").sessionAttr("memberId", 1))
            .andExpect(status().isOk())
            .andExpect(view().name("student/books"));
        mockMvc.perform(get("/student/fines").sessionAttr("role", "student").sessionAttr("memberId", 1))
            .andExpect(status().isOk())
            .andExpect(view().name("student/fines"));
        mockMvc.perform(get("/student/catalog").sessionAttr("role", "student"))
            .andExpect(status().isOk())
            .andExpect(view().name("student/catalog"));
        mockMvc.perform(get("/student/dashboard").sessionAttr("role", "student").sessionAttr("memberId", 1))
            .andExpect(status().isOk())
            .andExpect(view().name("student/dashboard"));
        mockMvc.perform(get("/staff/members").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/members"));
        mockMvc.perform(get("/staff/inventory").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/inventory"));
        mockMvc.perform(get("/student/reservations").sessionAttr("role", "student").sessionAttr("memberId", 1))
            .andExpect(status().isOk())
            .andExpect(view().name("student/reservations"));
        mockMvc.perform(get("/student/notifications").sessionAttr("role", "student").sessionAttr("memberId", 1))
            .andExpect(status().isOk())
            .andExpect(view().name("student/notifications"));
    }
}
