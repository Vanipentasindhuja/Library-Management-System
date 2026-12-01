package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

@WebMvcTest(StaffInventoryController.class)
@Import({WebConfig.class, AuthInterceptor.class})
class StaffInventoryWebTest {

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
    void heldCopyCannotBeMarkedDamaged() throws Exception {
        when(jdbc.queryForObject(contains("information_schema.check_constraints"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT Status FROM COPY"), eq(String.class), any(Object[].class)))
            .thenReturn("Available");
        when(reservationService.hasReadyHoldForCopy(44)).thenReturn(true);

        mockMvc.perform(post("/staff/inventory/44/condition")
                .param("newStatus", "Damaged")
                .param("_csrf", "csrf-test")
                .sessionAttr("role", "staff")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/inventory"))
            .andExpect(flash().attribute("err",
                "A reservation hold exists for this copy; release the hold before marking it damaged."));

        verify(jdbc, never()).update(contains("UPDATE COPY SET Status"), any(Object[].class));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
