package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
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

@WebMvcTest(StaffFineController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class StaffFineControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private FinePaymentService finePaymentService;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @Test
    void onlyStaffCanOpenFineManagement() throws Exception {
        when(finePaymentService.isPaymentSchemaAvailable()).thenReturn(false);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(anyString())).thenReturn(List.of());

        mockMvc.perform(get("/staff/fines").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/fines"));

        mockMvc.perform(get("/staff/fines").sessionAttr("role", "student"))
            .andExpect(status().isForbidden());
    }

    @Test
    void fineSearchFiltersUnpaidFinesByMemberOrIssueId() throws Exception {
        when(finePaymentService.isPaymentSchemaAvailable()).thenReturn(false);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mockMvc.perform(get("/staff/fines")
                .param("q", "3042")
                .sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/fines"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                .attribute("searchPerformed", true))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.containsString("3042")));

        verify(jdbc).queryForList(
            contains("WHERE F.Payment_Status='Unpaid' AND (IR.Member_ID=? OR IR.Issue_ID=?)"),
            eq(new Object[] {3042, 3042}));
    }

    @Test
    void staffDemoPaymentIsExplicitlyRecordedAsSimulation() throws Exception {
        when(jdbc.queryForObject(contains("COUNT(*) FROM LIBRARY_STAFF"), eq(Integer.class), eq(42)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT IR.Member_ID FROM FINE"), eq(Integer.class), eq(8)))
            .thenReturn(24);
        when(finePaymentService.recordSimulatedPayment(8, 24))
            .thenReturn(new FinePaymentService.SimulatedPayment(
                16, "SIM-16", new BigDecimal("15.00"), "2026-10-28 10:00:00"));

        mockMvc.perform(post("/staff/fines/8/record-demo-payment")
                .param("_csrf", "csrf-test")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("employeeId", 42))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/fines"))
            .andExpect(flash().attribute("msg",
                "Demo-only receipt SIM-16 recorded. No funds were collected or verified."));

        verify(finePaymentService).recordSimulatedPayment(8, 24);
    }

    @Test
    void memberCannotRecordStaffDemoPayment() throws Exception {
        mockMvc.perform(post("/staff/fines/8/record-demo-payment")
                .param("_csrf", "csrf-test")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().isForbidden());

        verifyNoInteractions(jdbc, finePaymentService);
    }
}
