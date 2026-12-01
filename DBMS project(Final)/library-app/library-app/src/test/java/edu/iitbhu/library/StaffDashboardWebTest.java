package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest(StaffController.class)
@Import({WebConfig.class, AuthInterceptor.class})
class StaffDashboardWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private ReservationService reservationService;

    @Test
    void dashboardRendersWhenReceiptMigrationHasNotBeenApplied() throws Exception {
        when(jdbc.queryForMap(anyString())).thenReturn(emptyDashboardStats());
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), eq("ACQUISITION_RECEIPT")))
            .thenReturn(0);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());

        mockMvc.perform(get("/staff/dashboard").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/dashboard"))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Staff dashboard")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString(
                "No issue, return, acquisition, or receipt activity recorded.")));
    }

    @Test
    void dashboardIncludesReceiptActivityWhenReceiptMigrationIsApplied() throws Exception {
        when(jdbc.queryForMap(anyString())).thenReturn(emptyDashboardStats());
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), eq("ACQUISITION_RECEIPT")))
            .thenReturn(1);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());

        mockMvc.perform(get("/staff/dashboard").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(view().name("staff/dashboard"));
        org.mockito.Mockito.verify(jdbc).queryForList(contains("FROM ACQUISITION_RECEIPT"));
    }

    @Test
    void dashboardShowsOnlyDatabaseBackedDamageHoldAndPaymentMetrics() throws Exception {
        when(jdbc.queryForMap(anyString())).thenReturn(metricsDashboardStats());
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), eq("ACQUISITION_RECEIPT")))
            .thenReturn(0);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), eq("RESERVATION_HOLD")))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("information_schema.tables"), eq(Integer.class), eq("SIMULATED_FINE_PAYMENT")))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("information_schema.check_constraints"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForList(anyString())).thenReturn(List.of());

        mockMvc.perform(get("/staff/dashboard").sessionAttr("role", "staff"))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Damaged:")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString(">2</strong>")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Awaiting collection:")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString(">1</strong>")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Recorded simulated payments:")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString(">3</strong>")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Rs 150</strong>")))
            .andExpect(content().string(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.containsString("not tracked by the current schema"))));

        verify(jdbc).queryForMap(contains("FROM SIMULATED_FINE_PAYMENT"));
        verify(jdbc).queryForMap(argThat(sql ->
            sql.contains("RESERVATION_HOLD") && sql.contains("NOT EXISTS")));
    }

    private static Map<String, Object> emptyDashboardStats() {
        return Map.ofEntries(
            Map.entry("Total_Book_Titles", 0),
            Map.entry("Total_Copies", 0),
            Map.entry("Available_Copies", 0),
            Map.entry("Issued_Copies", 0),
            Map.entry("Lost_Copies", 0),
            Map.entry("Active_Loans", 0),
            Map.entry("Overdue_Loans", 0),
            Map.entry("Active_Reservations", 0),
            Map.entry("Outstanding_Fines", 0),
            Map.entry("Paid_Fine_Count", 0));
    }

    private static Map<String, Object> metricsDashboardStats() {
        return Map.ofEntries(
            Map.entry("Total_Book_Titles", 0),
            Map.entry("Total_Copies", 0),
            Map.entry("Available_Copies", 0),
            Map.entry("Issued_Copies", 0),
            Map.entry("Lost_Copies", 0),
            Map.entry("Active_Loans", 0),
            Map.entry("Overdue_Loans", 0),
            Map.entry("Active_Reservations", 0),
            Map.entry("Outstanding_Fines", 0),
            Map.entry("Paid_Fine_Count", 0),
            Map.entry("Damaged_Copies", 2),
            Map.entry("Awaiting_Collection", 1),
            Map.entry("Recorded_Payment_Count", 3),
            Map.entry("Recorded_Payment_Amount", 150));
    }
}
