package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@WebMvcTest(StaffMembersController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class StaffMemberAccountWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @Test
    void staffCanUpdateAnExistingBorrowerUsernameAndPassword() throws Exception {
        when(transactionManager.getTransaction(any()))
            .thenReturn(mock(org.springframework.transaction.TransactionStatus.class));
        when(jdbc.queryForList(
            contains("WHERE Member_ID=? AND Role='student' FOR UPDATE"), eq(42100)))
            .thenReturn(List.of(Map.of("Username", "old.borrower")));
        when(jdbc.queryForObject(
            contains("SELECT COUNT(*) FROM USER_ACCOUNT WHERE Username=? AND Member_ID<>?"),
            eq(Integer.class), eq("new.borrower"), eq(42100)))
            .thenReturn(0);

        mockMvc.perform(post("/staff/members/42100/account")
                .param("_csrf", "csrf-test")
                .param("username", "new.borrower")
                .param("newPassword", "replacement-password")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/members"))
            .andExpect(flash().attribute(
                "msg", "Borrower login credentials updated for member 42100."));

        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE USER_ACCOUNT SET Username=?, Password_Hash=?"), args.capture());
        assertEquals("new.borrower", args.getValue()[0]);
        assertTrue(args.getValue()[1].toString().startsWith("$2"));
        assertEquals(42100, args.getValue()[2]);
    }

    @Test
    void staffCannotChangeAnUnknownBorrowerLogin() throws Exception {
        when(transactionManager.getTransaction(any()))
            .thenReturn(mock(org.springframework.transaction.TransactionStatus.class));
        when(jdbc.queryForList(
            contains("WHERE Member_ID=? AND Role='student' FOR UPDATE"), eq(42101)))
            .thenReturn(List.of());

        mockMvc.perform(post("/staff/members/42101/account")
                .param("_csrf", "csrf-test")
                .param("username", "new.borrower")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff"))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attributeExists("err"));
    }
}
