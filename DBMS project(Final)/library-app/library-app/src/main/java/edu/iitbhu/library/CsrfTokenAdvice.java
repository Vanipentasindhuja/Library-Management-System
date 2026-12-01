package edu.iitbhu.library;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class CsrfTokenAdvice {

    private static final SecureRandom RANDOM = new SecureRandom();

    @ModelAttribute
    public void addCsrfToken(jakarta.servlet.http.HttpSession session, Model model) {
        String token = (String) session.getAttribute("csrfToken");
        if (token == null) {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            session.setAttribute("csrfToken", token);
        }
        model.addAttribute("csrfToken", token);
    }
}
