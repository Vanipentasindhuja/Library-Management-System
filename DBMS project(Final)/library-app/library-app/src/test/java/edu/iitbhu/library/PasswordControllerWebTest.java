package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest(PasswordController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class PasswordControllerWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void memberChangesPasswordOnlyAfterCurrentPasswordMatches() throws Exception {
        String oldHash = new BCryptPasswordEncoder().encode("current-password");
        when(jdbc.queryForList(
            contains("WHERE Username=? AND Member_ID=? AND Role='student'"),
            eq("borrower"), eq(24)))
            .thenReturn(List.of(Map.of("Password_Hash", oldHash)));
        when(jdbc.update(
            contains("UPDATE USER_ACCOUNT SET Password_Hash=?"), org.mockito.ArgumentMatchers.any(Object[].class)))
            .thenReturn(1);

        mockMvc.perform(post("/student/account/password")
                .param("_csrf", "csrf-test")
                .param("currentPassword", "current-password")
                .param("newPassword", "new-password-123")
                .param("confirmPassword", "new-password-123")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24)
                .sessionAttr("username", "borrower"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/student/account/password"))
            .andExpect(flash().attribute("msg", "Your password was updated."));

        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE USER_ACCOUNT SET Password_Hash=?"), args.capture());
        assertTrue(args.getValue()[0].toString().startsWith("$2"));
        assertEquals("borrower", args.getValue()[1]);
        assertEquals(24, args.getValue()[2]);
    }

    @Test
    void memberCannotChangePasswordWithAnIncorrectCurrentPassword() throws Exception {
        when(jdbc.queryForList(
            contains("WHERE Username=? AND Member_ID=? AND Role='student'"),
            eq("borrower"), eq(24)))
            .thenReturn(List.of(Map.of(
                "Password_Hash", new BCryptPasswordEncoder().encode("different-password"))));

        mockMvc.perform(post("/student/account/password")
                .param("_csrf", "csrf-test")
                .param("currentPassword", "wrong-password")
                .param("newPassword", "new-password-123")
                .param("confirmPassword", "new-password-123")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24)
                .sessionAttr("username", "borrower"))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("err", "The current password is incorrect."));

        verify(jdbc, never()).update(
            contains("UPDATE USER_ACCOUNT SET Password_Hash=?"),
            org.mockito.ArgumentMatchers.any(Object[].class));
    }

    @Test
    void resetRequestPageAndMemberPasswordPageRender() throws Exception {
        mockMvc.perform(get("/forgot-password"))
            .andExpect(status().isOk())
            .andExpect(view().name("forgot-password"));

        mockMvc.perform(get("/student/account/password")
                .sessionAttr("role", "student")
                .sessionAttr("memberId", 24)
                .sessionAttr("username", "borrower"))
            .andExpect(status().isOk())
            .andExpect(view().name("student/password"));
    }

    @Test
    void expiredOrUnknownResetTokenShowsRequestAnotherLink() throws Exception {
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("PASSWORD_RESET_TOKEN")))
            .thenReturn(0);

        mockMvc.perform(get("/reset-password").param("token", "invalid-token"))
            .andExpect(status().isOk())
            .andExpect(view().name("reset-password"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                .model().attribute("validToken", false));
    }

    @Test
    void forgotPasswordPostRequiresCsrfEvenThoughItIsPublic() throws Exception {
        mockMvc.perform(post("/forgot-password").param("username", "borrower"))
            .andExpect(status().isForbidden());
    }
}
