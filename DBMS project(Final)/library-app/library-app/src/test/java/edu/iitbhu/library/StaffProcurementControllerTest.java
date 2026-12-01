package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

class StaffProcurementControllerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final StaffProcurementController controller =
        new StaffProcurementController(jdbc, mock(PlatformTransactionManager.class));

    StaffProcurementControllerTest() {
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.anyString())).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.anyString(), any(Object[].class)))
            .thenReturn(List.of());
    }

    @Test
    void acquisitionsPageProvidesDataForAnEmptyDatabase() {
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.acquisitions(null, null, null, null, null, model);

        assertEquals("staff/acquisitions", view);
        assertTrue(model.containsAttribute("acquisitions"));
        assertTrue(model.containsAttribute("books"));
        assertTrue(model.containsAttribute("vendors"));
        assertTrue(model.containsAttribute("expenditureByVendor"));
    }

    @Test
    void invalidAcquisitionDoesNotRunDatabaseWrites() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("employeeId", 42);
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.addAcquisition(
            2, 3, LocalDate.now(), 0, new BigDecimal("25.00"), session, redirect);

        assertEquals("redirect:/staff/acquisitions", view);
        assertTrue(redirect.getFlashAttributes().containsKey("err"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void futureOrderDateDoesNotRunDatabaseWrites() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("employeeId", 42);
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.addAcquisition(
            2, 3, LocalDate.now().plusDays(1), 1, new BigDecimal("25.00"), session, redirect);

        assertEquals("redirect:/staff/acquisitions", view);
        assertTrue(redirect.getFlashAttributes().containsKey("err"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void bookWithoutAnAuthorIsRejectedBeforeDatabaseAccess() {
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.addBook(
            "Test title", null, null, new BigDecimal("25.00"), 1, 1, null, redirect);

        assertEquals("redirect:/staff/books", view);
        assertTrue(redirect.getFlashAttributes().containsKey("err"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void identicalBookWithSameAuthorsIsNotInsertedAgain() {
        when(jdbc.queryForObject(contains("SELECT COUNT(*)"), eq(Integer.class), any(Object[].class)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("FOR UPDATE"), eq(Integer.class), any(Object[].class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("LOWER(TRIM(Title))"), eq(Integer.class), any(Object[].class)))
            .thenReturn(List.of(21));
        when(jdbc.queryForList(contains("FROM BOOK_AUTHOR"), any(Object[].class)))
            .thenReturn(List.of(Map.of(
                "First_Name", "Demo", "Middle_Name", "", "Last_Name", "Author")));

        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
        String view = controller.addBook(
            "Test title", null, null, new BigDecimal("25.00"), 1, 1, "Demo|Author", redirect);

        assertEquals("redirect:/staff/books", view);
        assertTrue(redirect.getFlashAttributes().get("msg").toString()
            .contains("already exists as Book ID 21"));
        verify(jdbc, never()).update(contains("INSERT INTO BOOK"), any(Object[].class));
    }

    @Test
    void identicalVendorIncludingContactDetailsIsNotInsertedAgain() {
        when(jdbc.queryForObject(contains("GET_LOCK"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForObject(contains("RELEASE_LOCK"), eq(Integer.class)))
            .thenReturn(1);
        when(jdbc.queryForList(contains("FROM VENDOR WHERE LOWER(TRIM(First_Name))=?"),
                any(Object[].class)))
            .thenReturn(List.of(Map.of("Vendor_ID", 31)));
        when(jdbc.queryForList(contains("SELECT Phone_Number"), eq(String.class), eq(31)))
            .thenReturn(List.of("9876543210"));
        when(jdbc.queryForList(contains("SELECT Email"), eq(String.class), eq(31)))
            .thenReturn(List.of("vendor@example.com"));

        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
        String view = controller.addVendor(
            "Demo", null, "Vendor", "Main Road", "Varanasi", "UP", "221001",
            "9876543210", "vendor@example.com", redirect);

        assertEquals("redirect:/staff/vendors", view);
        assertTrue(redirect.getFlashAttributes().get("msg").toString()
            .contains("already exists as Vendor ID 31"));
        verify(jdbc, never()).update(contains("INSERT INTO VENDOR"), any(Object[].class));
    }

    @Test
    void invalidDateRangeSkipsAcquisitionAndExpenditureQueries() {
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.acquisitions(
            null, null, null, LocalDate.of(2026, 10, 26), LocalDate.of(2026, 10, 25), model);

        assertEquals("staff/acquisitions", view);
        assertTrue(model.containsAttribute("err"));
        assertEquals(List.of(), model.get("acquisitions"));
        assertEquals(List.of(), model.get("expenditureByVendor"));
        assertTrue(jdbcQueries().stream().noneMatch(sql -> sql.contains("FROM ACQUISITION AC")));
        assertTrue(jdbcQueries().stream().noneMatch(sql -> sql.contains("FROM VENDOR V LEFT JOIN ACQUISITION")));
    }

    @Test
    void vendorDateRangeFilterUsesOneValidJoinAndWhereClause() {
        controller.acquisitions(
            null, 5, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), new ExtendedModelMap());

        assertTrue(jdbcQueries().stream().anyMatch(sql ->
            sql.contains("FROM VENDOR V LEFT JOIN ACQUISITION AC ON AC.Vendor_ID=V.Vendor_ID "
                + "AND AC.Order_Date>=? AND AC.Order_Date<=? WHERE V.Vendor_ID=? GROUP BY")
                && sql.contains("SUM(AC.Purchase_Price * AC.Quantity)")));
    }

    @Test
    void receiptRejectsNonPositiveQuantityWithoutDatabaseWrites() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("employeeId", 42);
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller.receiveAcquisition(12, 0, session, redirect);

        assertEquals("redirect:/staff/acquisitions", view);
        assertTrue(redirect.getFlashAttributes().containsKey("err"));
        verifyNoInteractions(jdbc);
    }

    private List<String> jdbcQueries() {
        return Mockito.mockingDetails(jdbc).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("queryForList"))
            .map(invocation -> invocation.getArgument(0, String.class))
            .toList();
    }
}
