package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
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

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

@WebMvcTest(StaffMembersController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class StaffMemberTypesWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @ParameterizedTest
    @CsvSource({"2,Faculty", "3,Research Scholar", "4,Staff"})
    void staffCanCreateNonStudentBorrowersWithoutStudentSubtypeFields(
            int categoryId, String categoryName) throws Exception {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
            .thenReturn(mock(TransactionStatus.class));
        when(jdbc.queryForMap(contains("SELECT Category_Name"), eq(categoryId)))
            .thenReturn(Map.of("Category_Name", categoryName));
        when(jdbc.queryForObject(
            contains("SELECT COUNT(*) FROM MEMBER WHERE Member_ID=?"),
            eq(Integer.class), eq(41000 + categoryId)))
            .thenReturn(0);

        mockMvc.perform(post("/staff/members")
                .param("_csrf", "csrf-test")
                .param("memberId", Integer.toString(41000 + categoryId))
                .param("firstName", "Borrower")
                .param("lastName", "Example")
                .param("categoryId", Integer.toString(categoryId))
                .param("caste", "")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/members"))
            .andExpect(flash().attribute("msg", "Member " + (41000 + categoryId) + " was added."));

        verify(jdbc).update(contains("INSERT INTO MEMBER (Member_ID"), any(Object[].class));
        verify(jdbc, never()).update(contains("INSERT INTO STUDENT"), any(Object[].class));
    }

    @Test
    void staffCanCreateLoginForExistingNonStudentBorrower() throws Exception {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
            .thenReturn(mock(TransactionStatus.class));
        when(jdbc.queryForObject(
            contains("SELECT Member_ID FROM MEMBER WHERE Member_ID=? FOR UPDATE"),
            eq(Integer.class), eq(42001)))
            .thenReturn(42001);
        when(jdbc.queryForObject(
            contains("SELECT COUNT(*) FROM USER_ACCOUNT WHERE Member_ID=? OR Username=?"),
            eq(Integer.class), eq(42001), eq("faculty.login")))
            .thenReturn(0);

        mockMvc.perform(post("/staff/members/account")
                .param("_csrf", "csrf-test")
                .param("memberId", "42001")
                .param("username", "faculty.login")
                .param("password", "secure-demo-password")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/members"))
            .andExpect(flash().attribute("msg", "Borrower login created for member 42001."));

        verify(jdbc).update(contains("INSERT INTO USER_ACCOUNT"), any(Object[].class));
    }

    @Test
    void existingBorrowerLoginRejectsUnknownMemberWithoutInserting() throws Exception {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
            .thenReturn(mock(TransactionStatus.class));
        when(jdbc.queryForObject(
            contains("SELECT Member_ID FROM MEMBER WHERE Member_ID=? FOR UPDATE"),
            eq(Integer.class), eq(42002)))
            .thenThrow(new org.springframework.dao.EmptyResultDataAccessException(1));

        mockMvc.perform(post("/staff/members/account")
                .param("_csrf", "csrf-test")
                .param("memberId", "42002")
                .param("username", "missing.member")
                .param("password", "secure-demo-password")
                .sessionAttr("csrfToken", "csrf-test")
                .sessionAttr("role", "staff"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/staff/members"))
            .andExpect(flash().attribute("err",
                "No existing member record was found; no login was created."));

        verify(jdbc, never()).update(contains("INSERT INTO USER_ACCOUNT"), any(Object[].class));
    }
}
