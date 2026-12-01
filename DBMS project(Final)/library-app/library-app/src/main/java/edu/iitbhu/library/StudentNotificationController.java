package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StudentNotificationController {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public StudentNotificationController(
            JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @GetMapping("/student/notifications")
    public String preferences(HttpSession session, Model model) {
        int memberId = ((Number) session.getAttribute("memberId")).intValue();
        boolean available = tableExists("MEMBER_NOTIFICATION_PREFERENCE");
        boolean optedIn = false;
        if (available) {
            List<java.util.Map<String, Object>> rows = jdbc.queryForList(
                "SELECT Email_Opt_In FROM MEMBER_NOTIFICATION_PREFERENCE WHERE Member_ID=?",
                memberId);
            if (!rows.isEmpty()) {
                Object value = rows.get(0).get("Email_Opt_In");
                optedIn = Boolean.TRUE.equals(value)
                    || value instanceof Number number && number.intValue() == 1;
            }
        }
        model.addAttribute("preferencesAvailable", available);
        model.addAttribute("emailOptIn", optedIn);
        model.addAttribute("hasValidEmail", hasValidEmail(memberId));
        return "student/notifications";
    }

    @PostMapping("/student/notifications/email")
    public String updateEmailPreference(
            @RequestParam(defaultValue = "false") boolean emailOptIn,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        int memberId = ((Number) session.getAttribute("memberId")).intValue();
        try {
            if (!tableExists("MEMBER_NOTIFICATION_PREFERENCE")) {
                redirectAttributes.addFlashAttribute("err",
                    "Email preferences are unavailable until the notification migration is applied.");
            } else if (emailOptIn && !hasValidEmail(memberId)) {
                redirectAttributes.addFlashAttribute("err",
                    "Add a valid email address to your library membership before opting in.");
            } else {
                transactions.executeWithoutResult(status -> {
                    jdbc.update(
                        "INSERT INTO MEMBER_NOTIFICATION_PREFERENCE (Member_ID, Email_Opt_In) VALUES (?,?) " +
                        "ON DUPLICATE KEY UPDATE Email_Opt_In=VALUES(Email_Opt_In), Updated_At=CURRENT_TIMESTAMP",
                        memberId, emailOptIn);
                    if (!emailOptIn && tableExists("EMAIL_OUTBOX")) {
                        jdbc.update(
                            "UPDATE EMAIL_OUTBOX SET Delivery_Status='Failed', " +
                            "Last_Error='Member opted out before delivery' " +
                            "WHERE Member_ID=? AND Delivery_Status='Pending'",
                            memberId);
                    }
                });
                redirectAttributes.addFlashAttribute("msg",
                    emailOptIn ? "Email notifications are enabled." : "Email notifications are disabled.");
            }
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "Your email preference was not saved. Please try again.");
        }
        return "redirect:/student/notifications";
    }

    private boolean hasValidEmail(int memberId) {
        List<java.util.Map<String, Object>> addresses =
            jdbc.queryForList("SELECT Email FROM MEMBER_EMAIL WHERE Member_ID=?", memberId);
        List<String> emails = addresses.stream().map(row -> (String) row.get("Email")).toList();
        return emails.stream().anyMatch(EmailAddressValidator::isValid);
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, tableName);
        return count != null && count > 0;
    }
}
