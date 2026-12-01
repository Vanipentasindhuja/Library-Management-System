package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LoginController.class)
@Import({WebConfig.class, AuthInterceptor.class, CsrfTokenAdvice.class})
class MemberLoginWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @Test
    void borrowerWithoutStudentSubtypeCanSignInToMemberPortal() throws Exception {
        Map<String, Object> account = new HashMap<>();
        account.put("Password_Hash", new BCryptPasswordEncoder().encode("test-password"));
        account.put("Role", "student");
        account.put("Member_ID", 37);
        account.put("Employee_ID", null);
        when(jdbc.queryForList(contains("FROM USER_ACCOUNT"), eq("faculty.borrower")))
            .thenReturn(List.of(account));

        mockMvc.perform(post("/login")
                .param("_csrf", "csrf-test")
                .param("username", "faculty.borrower")
                .param("password", "test-password")
                .sessionAttr("csrfToken", "csrf-test"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/student/dashboard"));

        verify(jdbc).queryForList(contains("FROM USER_ACCOUNT"), eq("faculty.borrower"));
    }
}
