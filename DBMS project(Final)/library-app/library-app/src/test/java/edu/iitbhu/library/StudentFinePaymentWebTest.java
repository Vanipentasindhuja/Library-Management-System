package edu.iitbhu.library;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest(StudentController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class StudentFinePaymentWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @Test
    void memberCannotRecordASimulatedPayment() throws Exception {
        mockMvc.perform(post("/student/fines/8/simulate-payment")
                .param("_csrf", "csrf-test")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().isNotFound());
    }

    @Test
    void memberCannotAccessPaymentReceiptRoute() throws Exception {
        mockMvc.perform(get("/student/fines/receipt/16")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().isNotFound());
    }

    @Test
    void invalidCsrfTokenIsRejectedBeforePaymentRouteLookup() throws Exception {
        mockMvc.perform(post("/student/fines/8/simulate-payment")
                .param("_csrf", "wrong")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().isForbidden());
    }
}
