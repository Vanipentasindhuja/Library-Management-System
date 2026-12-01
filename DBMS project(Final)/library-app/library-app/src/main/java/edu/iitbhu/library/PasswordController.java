package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PasswordController {

    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordController.class);
    private static final String RESET_MESSAGE =
        "If the member account and registered email are eligible, a password reset link will be sent.";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final JavaMailSender mailSender;
    private final SecureRandom secureRandom = new SecureRandom();
    private final String senderAddress;
    private final String publicBaseUrl;
    private final boolean mailConfigured;

    public PasswordController(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            JavaMailSender mailSender,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword,
            @Value("${library.mail.from:}") String senderAddress,
            @Value("${library.public-base-url:http://localhost:8080}") String publicBaseUrl) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.mailSender = mailSender;
        this.senderAddress = senderAddress;
        this.publicBaseUrl = publicBaseUrl;
        this.mailConfigured = EmailAddressValidator.isValid(mailUsername)
            && mailPassword != null && !mailPassword.isBlank()
            && EmailAddressValidator.isValid(senderAddress);
    }

    @GetMapping("/forgot-password")
    public String forgotPasswordForm() {
        return "forgot-password";
    }

    @PostMapping("/forgot-password")
    public String requestPasswordReset(
            @RequestParam(defaultValue = "") String username,
            RedirectAttributes redirectAttributes) {
        if (!tableExists("PASSWORD_RESET_TOKEN")) {
            redirectAttributes.addFlashAttribute("error",
                "Password recovery is not available until database migration 12 has been applied.");
            return "redirect:/forgot-password";
        }
        if (!mailConfigured) {
            LOGGER.warn("Member password recovery is unavailable because SMTP is not configured.");
            redirectAttributes.addFlashAttribute("error",
                "Password recovery email is not configured. Please contact library staff.");
            return "redirect:/forgot-password";
        }

        try {
            List<Map<String, Object>> accounts = jdbc.queryForList(
                "SELECT Username, Member_ID FROM USER_ACCOUNT " +
                "WHERE Username=? AND Role='student' AND Member_ID IS NOT NULL",
                username.trim());
            if (!accounts.isEmpty()) {
                String accountName = (String) accounts.get(0).get("Username");
                int memberId = ((Number) accounts.get(0).get("Member_ID")).intValue();
                List<String> addresses = jdbc.queryForList(
                    "SELECT Email FROM MEMBER_EMAIL WHERE Member_ID=? ORDER BY Email",
                    String.class, memberId);
                String recipient = addresses.stream().filter(EmailAddressValidator::isValid)
                    .findFirst().orElse(null);
                if (recipient != null) {
                    sendResetLink(accountName, recipient);
                }
            }
        } catch (DataAccessException e) {
            LOGGER.error("Member password recovery request could not be processed.", e);
            redirectAttributes.addFlashAttribute("error",
                "Password recovery is temporarily unavailable. Please contact library staff.");
            return "redirect:/forgot-password";
        }

        redirectAttributes.addFlashAttribute("msg", RESET_MESSAGE);
        return "redirect:/forgot-password";
    }

    @GetMapping("/reset-password")
    public String resetPasswordForm(
            @RequestParam(defaultValue = "") String token,
            Model model) {
        model.addAttribute("token", token);
        model.addAttribute("validToken", !token.isBlank()
            && tableExists("PASSWORD_RESET_TOKEN")
            && findResetToken(token) != null);
        return "reset-password";
    }

    @PostMapping("/reset-password")
    public String resetPassword(
            @RequestParam(defaultValue = "") String token,
            @RequestParam(defaultValue = "") String newPassword,
            @RequestParam(defaultValue = "") String confirmPassword,
            RedirectAttributes redirectAttributes) {
        if (!passwordsValid(newPassword, confirmPassword)) {
            redirectAttributes.addFlashAttribute("error",
                "Use a matching password between 8 and 72 UTF-8 bytes.");
            redirectAttributes.addFlashAttribute("token", token);
            return "redirect:/reset-password?token=" + encodeQueryValue(token);
        }
        if (!tableExists("PASSWORD_RESET_TOKEN") || token.isBlank()) {
            redirectAttributes.addFlashAttribute("error",
                "This password reset link is invalid or expired. Request a new link.");
            return "redirect:/forgot-password";
        }

        try {
            Boolean changed = transactions.execute(status -> {
                List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT Token_ID, Username FROM PASSWORD_RESET_TOKEN " +
                    "WHERE Token_Hash=? AND Used_At IS NULL AND Expires_At>CURRENT_TIMESTAMP FOR UPDATE",
                    hashToken(token));
                if (rows.isEmpty()) {
                    return false;
                }
                long tokenId = ((Number) rows.get(0).get("Token_ID")).longValue();
                String username = (String) rows.get(0).get("Username");
                int accountUpdated = jdbc.update(
                    "UPDATE USER_ACCOUNT SET Password_Hash=? WHERE Username=? AND Role='student'",
                    passwordEncoder.encode(newPassword), username);
                if (accountUpdated != 1) {
                    return false;
                }
                jdbc.update(
                    "UPDATE PASSWORD_RESET_TOKEN SET Used_At=CURRENT_TIMESTAMP WHERE Token_ID=?",
                    tokenId);
                jdbc.update(
                    "DELETE FROM PASSWORD_RESET_TOKEN WHERE Username=? AND Token_ID<>?",
                    username, tokenId);
                return true;
            });
            if (Boolean.TRUE.equals(changed)) {
                redirectAttributes.addFlashAttribute("msg",
                    "Password updated. Sign in with your new password.");
                return "redirect:/login";
            }
        } catch (DataAccessException e) {
            LOGGER.error("Member password reset could not be completed.", e);
            redirectAttributes.addFlashAttribute("error",
                "Password reset is temporarily unavailable. Request a new link or contact library staff.");
            return "redirect:/forgot-password";
        }
        redirectAttributes.addFlashAttribute("error",
            "This password reset link is invalid or expired. Request a new link.");
        return "redirect:/forgot-password";
    }

    @GetMapping("/student/account/password")
    public String changePasswordForm(HttpSession session, Model model) {
        model.addAttribute("username", session.getAttribute("username"));
        return "student/password";
    }

    @PostMapping("/student/account/password")
    public String changePassword(
            @RequestParam(defaultValue = "") String currentPassword,
            @RequestParam(defaultValue = "") String newPassword,
            @RequestParam(defaultValue = "") String confirmPassword,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        Object memberValue = session.getAttribute("memberId");
        Object usernameValue = session.getAttribute("username");
        if (!(memberValue instanceof Number memberNumber) || !(usernameValue instanceof String username)) {
            return "redirect:/login";
        }
        if (!passwordsValid(newPassword, confirmPassword)) {
            redirectAttributes.addFlashAttribute("err",
                "Use a matching password between 8 and 72 UTF-8 bytes.");
            return "redirect:/student/account/password";
        }

        try {
            List<Map<String, Object>> accounts = jdbc.queryForList(
                "SELECT Password_Hash FROM USER_ACCOUNT " +
                "WHERE Username=? AND Member_ID=? AND Role='student'",
                username, memberNumber.intValue());
            if (accounts.isEmpty()
                    || !passwordEncoder.matches(currentPassword, (String) accounts.get(0).get("Password_Hash"))) {
                redirectAttributes.addFlashAttribute("err", "The current password is incorrect.");
                return "redirect:/student/account/password";
            }
            int updated = jdbc.update(
                "UPDATE USER_ACCOUNT SET Password_Hash=? " +
                "WHERE Username=? AND Member_ID=? AND Role='student'",
                passwordEncoder.encode(newPassword), username, memberNumber.intValue());
            if (updated != 1) {
                redirectAttributes.addFlashAttribute("err", "Password was not updated. Please retry.");
                return "redirect:/student/account/password";
            }
            redirectAttributes.addFlashAttribute("msg", "Your password was updated.");
        } catch (DataAccessException e) {
            LOGGER.error("Member password change could not be completed.", e);
            redirectAttributes.addFlashAttribute("err",
                "Password could not be updated. Please try again.");
        }
        return "redirect:/student/account/password";
    }

    private void sendResetLink(String username, String recipient) {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM PASSWORD_RESET_TOKEN WHERE Username=?", username);
            jdbc.update(
                "INSERT INTO PASSWORD_RESET_TOKEN (Username, Token_Hash, Expires_At) " +
                "VALUES (?,?,DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 30 MINUTE))",
                username, hashToken(token));
        });

        String link = publicBaseUrl.replaceAll("/+$", "") + "/reset-password?token=" + encodeQueryValue(token);
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(senderAddress);
        mail.setTo(recipient);
        mail.setSubject("Library account password reset");
        mail.setText("Use this one-time link within 30 minutes to reset your library account password:\n\n"
            + link + "\n\nIf you did not request this, ignore this email.");
        try {
            mailSender.send(mail);
        } catch (MailException e) {
            LOGGER.warn("Password reset email delivery failed ({}).", e.getClass().getSimpleName());
        }
    }

    private Map<String, Object> findResetToken(String token) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT Token_ID FROM PASSWORD_RESET_TOKEN " +
            "WHERE Token_Hash=? AND Used_At IS NULL AND Expires_At>CURRENT_TIMESTAMP",
            hashToken(token));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, tableName);
        return count != null && count > 0;
    }

    private static String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required for password-reset token hashing.", e);
        }
    }

    private static boolean passwordsValid(String password, String confirmation) {
        int byteLength = password.getBytes(StandardCharsets.UTF_8).length;
        return password.length() >= 8 && byteLength <= 72 && password.equals(confirmation);
    }

    private static String encodeQueryValue(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
