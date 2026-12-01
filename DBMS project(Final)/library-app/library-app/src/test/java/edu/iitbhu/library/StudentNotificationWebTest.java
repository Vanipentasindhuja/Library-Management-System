package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

@WebMvcTest(StudentNotificationController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class StudentNotificationWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @Test
    void borrowerCanOptInOnlyWithAValidRegisteredEmail() throws Exception {
        when(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any(TransactionDefinition.class)))
            .thenReturn(mock(TransactionStatus.class));
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("MEMBER_NOTIFICATION_PREFERENCE")))
            .thenReturn(1);
        when(jdbc.queryForList(contains("FROM MEMBER_EMAIL"), eq(24)))
            .thenReturn(List.of(Map.of("Email", "member@example.com")));

        mockMvc.perform(post("/student/notifications/email")
                .param("_csrf", "csrf-test")
                .param("emailOptIn", "true")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/student/notifications"))
            .andExpect(flash().attribute("msg", "Email notifications are enabled."));

        verify(jdbc).update(
            contains("INSERT INTO MEMBER_NOTIFICATION_PREFERENCE"), eq(24), eq(true));
    }

    @Test
    void invalidEmailCannotBeUsedToOptIn() throws Exception {
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("MEMBER_NOTIFICATION_PREFERENCE")))
            .thenReturn(1);
        when(jdbc.queryForList(contains("FROM MEMBER_EMAIL"), eq(24)))
            .thenReturn(List.of(Map.of("Email", "not-an-email")));

        mockMvc.perform(post("/student/notifications/email")
                .param("_csrf", "csrf-test")
                .param("emailOptIn", "true")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attributeExists("err"));

        verify(jdbc, never()).update(
            contains("INSERT INTO MEMBER_NOTIFICATION_PREFERENCE"), eq(24), eq(true));
    }

    @Test
    void optingOutCancelsPendingEmailsInTheSameTransaction() throws Exception {
        when(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any(TransactionDefinition.class)))
            .thenReturn(mock(TransactionStatus.class));
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("MEMBER_NOTIFICATION_PREFERENCE")))
            .thenReturn(1);
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("EMAIL_OUTBOX")))
            .thenReturn(1);

        mockMvc.perform(post("/student/notifications/email")
                .param("_csrf", "csrf-test")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("msg", "Email notifications are disabled."));

        verify(jdbc).update(
            contains("UPDATE EMAIL_OUTBOX SET Delivery_Status='Failed'"), eq(24));
    }
}
