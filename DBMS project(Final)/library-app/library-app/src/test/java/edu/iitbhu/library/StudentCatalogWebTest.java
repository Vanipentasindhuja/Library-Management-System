package edu.iitbhu.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
class StudentCatalogWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JdbcTemplate jdbc;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    @Test
    void catalogSearchIncludesActiveHoldCountsAndSearchFilters() throws Exception {
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("RESERVATION_HOLD")))
            .thenReturn(1);
        when(jdbc.queryForObject(
            contains("SELECT COUNT(*) FROM BOOK B"), eq(Integer.class), any(Object[].class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("AS On_Hold_Copies"), any(Object[].class)))
            .thenReturn(List.of(Map.of(
                "Book_ID", 10, "Title", "Example", "Authors", "A Writer",
                "Section_Name", "General", "Type_Name", "Textbook",
                "Available_Copies", 0, "On_Hold_Copies", 1)));

        mockMvc.perform(get("/student/catalog")
                .param("q", "Writer")
                .sessionAttr("role", "student"))
            .andExpect(status().isOk())
            .andExpect(view().name("student/catalog"))
            .andExpect(model().attribute("holdsAvailable", true))
            .andExpect(model().attribute("q", "Writer"));

        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForList(contains("AS On_Hold_Copies"), args.capture());
        assertArrayEquals(new Object[]{"Writer", "%Writer%", "%Writer%", 20, 0}, args.getValue());
    }

    @Test
    void catalogSearchWorksWithoutTheOptionalHoldMigration() throws Exception {
        when(jdbc.queryForObject(
            contains("information_schema.tables"), eq(Integer.class), eq("RESERVATION_HOLD")))
            .thenReturn(0);
        when(jdbc.queryForObject(
            contains("SELECT COUNT(*) FROM BOOK B"), eq(Integer.class), any(Object[].class)))
            .thenReturn(0);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        mockMvc.perform(get("/student/catalog").param("q", "history")
                .sessionAttr("role", "student"))
            .andExpect(status().isOk())
            .andExpect(view().name("student/catalog"))
            .andExpect(model().attribute("holdsAvailable", false));
    }
}
