package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StaffFineController {

    private final JdbcTemplate jdbc;
    private final FinePaymentService finePaymentService;

    public StaffFineController(JdbcTemplate jdbc, FinePaymentService finePaymentService) {
        this.jdbc = jdbc;
        this.finePaymentService = finePaymentService;
    }

    @GetMapping("/staff/fines")
    public String fines(@RequestParam(defaultValue = "") String q, Model model) {
        boolean paymentSchemaAvailable = finePaymentService.isPaymentSchemaAvailable();
        String search = q.trim();
        Integer searchId = null;
        if (!search.isEmpty()) {
            try {
                searchId = Integer.valueOf(search);
                if (searchId <= 0) {
                    searchId = null;
                }
            } catch (NumberFormatException e) {
                searchId = null;
            }
        }
        model.addAttribute("paymentSchemaAvailable", paymentSchemaAvailable);
        model.addAttribute("q", search);
        model.addAttribute("searchPerformed", searchId != null);
        List<Map<String, Object>> unpaidFines = List.of();
        List<Map<String, Object>> paymentHistory = List.of();
        if (searchId != null) {
            unpaidFines = jdbc.queryForList(
                "SELECT F.Fine_ID, F.Issue_ID, IR.Member_ID, " +
                "CONCAT(M.First_Name,' ',M.Last_Name) AS Member_Name, B.Title, " +
                "F.Days_Late, F.Fine_Amount " +
                "FROM FINE F JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
                "JOIN MEMBER M ON M.Member_ID=IR.Member_ID " +
                "JOIN COPY C ON C.Copy_ID=IR.Copy_ID JOIN BOOK B ON B.Book_ID=C.Book_ID " +
                "WHERE F.Payment_Status='Unpaid' AND (IR.Member_ID=? OR IR.Issue_ID=?) " +
                "ORDER BY F.Fine_ID DESC LIMIT 200",
                searchId, searchId);
            if (paymentSchemaAvailable) {
                paymentHistory = jdbc.queryForList(
                "SELECT P.Payment_ID, P.Receipt_Number, P.Fine_ID, P.Member_ID, " +
                "CONCAT(M.First_Name,' ',M.Last_Name) AS Member_Name, B.Title, P.Amount, P.Paid_At " +
                "FROM SIMULATED_FINE_PAYMENT P JOIN MEMBER M ON M.Member_ID=P.Member_ID " +
                "JOIN FINE F ON F.Fine_ID=P.Fine_ID " +
                "JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
                "JOIN COPY C ON C.Copy_ID=IR.Copy_ID JOIN BOOK B ON B.Book_ID=C.Book_ID " +
                "WHERE IR.Member_ID=? OR IR.Issue_ID=? " +
                "ORDER BY P.Paid_At DESC, P.Payment_ID DESC LIMIT 200",
                searchId, searchId);
            }
        } else if (!search.isEmpty()) {
            model.addAttribute("err", "Enter a positive numeric member ID or issue ID.");
        }
        model.addAttribute("unpaidFines", unpaidFines);
        model.addAttribute("paymentHistory", paymentHistory);
        return "staff/fines";
    }

    @PostMapping("/staff/fines/{fineId}/record-demo-payment")
    public String recordDemoPayment(
            @PathVariable int fineId,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        if (!(session.getAttribute("employeeId") instanceof Number employeeId)) {
            redirectAttributes.addFlashAttribute("err", "A valid staff account is required.");
            return "redirect:/staff/fines";
        }
        try {
            Integer staffExists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM LIBRARY_STAFF WHERE Employee_ID=?",
                Integer.class, employeeId.intValue());
            if (staffExists == null || staffExists != 1) {
                redirectAttributes.addFlashAttribute("err", "The signed-in staff record could not be verified.");
                return "redirect:/staff/fines";
            }
            Integer memberId = jdbc.queryForObject(
                "SELECT IR.Member_ID FROM FINE F " +
                "JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
                "WHERE F.Fine_ID=? AND F.Payment_Status='Unpaid'",
                Integer.class, fineId);
            FinePaymentService.SimulatedPayment payment =
                finePaymentService.recordSimulatedPayment(fineId, memberId);
            redirectAttributes.addFlashAttribute("msg",
                "Demo-only receipt " + payment.receiptNumber()
                    + " recorded. No funds were collected or verified.");
        } catch (EmptyResultDataAccessException e) {
            redirectAttributes.addFlashAttribute("err", "No unpaid fine was found with that ID.");
        } catch (FinePaymentException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "The demo payment was not recorded. No payment state was changed.");
        }
        return "redirect:/staff/fines";
    }
}
