package edu.iitbhu.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthInterceptorTest {

    private final AuthInterceptor interceptor = new AuthInterceptor();

    @Test
    void unauthenticatedStaffRequestRedirectsToLogin() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/staff/acquisitions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals("/login", response.getRedirectedUrl());
    }

    @Test
    void unauthenticatedRedirectIncludesConfiguredContextPath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/staff/acquisitions");
        request.setContextPath("/library");
        request.setServletPath("/staff/acquisitions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals("/library/login", response.getRedirectedUrl());
    }

    @Test
    void studentCannotAccessStaffManagementRoute() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/staff/vendors");
        HttpSession session = request.getSession();
        session.setAttribute("role", "student");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void staffCanAccessStaffManagementRoute() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/staff/acquisitions");
        request.getSession().setAttribute("role", "staff");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, new Object()));
    }

    @Test
    void studentCannotPostPhysicalCopyReceipt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(
            "POST", "/staff/acquisitions/12/receive");
        request.getSession().setAttribute("role", "student");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void postWithoutValidCsrfTokenIsRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
        request.getSession().setAttribute("csrfToken", "expected-token");
        request.addParameter("_csrf", "incorrect-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(403, response.getStatus());
    }

    @Test
    void postWithSessionCsrfTokenIsAccepted() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
        request.getSession().setAttribute("csrfToken", "expected-token");
        request.addParameter("_csrf", "expected-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, new Object()));
    }
}
