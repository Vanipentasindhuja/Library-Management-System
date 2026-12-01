package edu.iitbhu.library;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Runs BEFORE every /staff/** and /student/** request and enforces the role. */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        HttpSession session = request.getSession(false);
        String role = (session == null) ? null : (String) session.getAttribute("role");
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) {
            path = request.getRequestURI();
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        boolean staffArea = path.startsWith("/staff/");
        boolean studentArea = path.startsWith("/student/");

        if ((staffArea || studentArea) && role == null) {
            response.sendRedirect(contextPath + "/login");
            return false;
        }
        if ((staffArea && !"staff".equals(role)) || (studentArea && !"student".equals(role))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);   // wrong portal
            return false;
        }
        if ("POST".equals(request.getMethod()) && !validCsrfToken(request, session)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Invalid CSRF token.");
            return false;
        }
        return true;
    }

    private boolean validCsrfToken(HttpServletRequest request, HttpSession session) {
        if (session == null) {
            return false;
        }
        String expected = (String) session.getAttribute("csrfToken");
        String supplied = request.getParameter("_csrf");
        return expected != null && supplied != null
            && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }
}
