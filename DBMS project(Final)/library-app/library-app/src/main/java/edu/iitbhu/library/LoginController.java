package edu.iitbhu.library;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class LoginController {

    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public LoginController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/login";
    }

    @GetMapping("/login")
    public String loginForm(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute("role") != null) {
            return "staff".equals(session.getAttribute("role"))
                    ? "redirect:/staff/dashboard" : "redirect:/student/dashboard";
        }
        return "login";
    }

    @PostMapping("/login")
    public String login(@RequestParam String username, @RequestParam String password,
                        HttpServletRequest request, Model model) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT Password_Hash, Role, Member_ID, Employee_ID FROM USER_ACCOUNT WHERE Username=?",
            username.trim());

        if (rows.isEmpty() || !encoder.matches(password, (String) rows.get(0).get("Password_Hash"))) {
            model.addAttribute("error", "Invalid username or password.");
            return "login";
        }

        Map<String, Object> user = rows.get(0);
        HttpSession session = request.getSession(true);
        request.changeSessionId();                       // new session id after login (security)
        session.setAttribute("role", user.get("Role"));
        session.setAttribute("memberId", user.get("Member_ID"));
        session.setAttribute("employeeId", user.get("Employee_ID"));
        session.setAttribute("username", username.trim());

        return "staff".equals(user.get("Role")) ? "redirect:/staff/dashboard" : "redirect:/student/dashboard";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return "redirect:/login";
    }
}
