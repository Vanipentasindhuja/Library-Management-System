package edu.iitbhu.library;

import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class StaffInventoryController {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ReservationService reservationService;

    public StaffInventoryController(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            ReservationService reservationService) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.reservationService = reservationService;
    }

    @GetMapping("/staff/inventory")
    public String inventory(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            Model model) {
        String filter = " WHERE (?='' OR CAST(C.Copy_ID AS CHAR) LIKE ? OR C.Accession_Number LIKE ? " +
            "OR B.Title LIKE ?)";
        List<Object> baseArgs = new ArrayList<>(List.of(
            q.trim(), "%" + q.trim() + "%", "%" + q.trim() + "%", "%" + q.trim() + "%"));
        boolean validStatus = List.of("", "Available", "Issued", "Lost", "Damaged").contains(status);
        if (validStatus && !status.isEmpty()) {
            filter += " AND C.Status=?";
            baseArgs.add(status);
        } else {
            status = "";
        }
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM COPY C JOIN BOOK B ON B.Book_ID=C.Book_ID" + filter,
            Integer.class, baseArgs.toArray());
        int total = count == null ? 0 : count;
        int pageSize = 25;
        int totalPages = Math.max(1, (total + pageSize - 1) / pageSize);
        int currentPage = Math.min(Math.max(page, 1), totalPages);
        List<Object> args = new ArrayList<>(baseArgs);
        args.add(pageSize);
        args.add((currentPage - 1) * pageSize);
        model.addAttribute("copies", jdbc.queryForList(
            "SELECT C.Copy_ID, C.Book_ID, B.Title, C.Accession_Number, C.Status, C.Acquisition_ID " +
            "FROM COPY C JOIN BOOK B ON B.Book_ID=C.Book_ID" + filter +
            " ORDER BY B.Title, C.Copy_ID LIMIT ? OFFSET ?", args.toArray()));
        model.addAttribute("q", q);
        model.addAttribute("status", status);
        model.addAttribute("currentPage", currentPage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("damageFeatureAvailable", supportsDamagedCopies());
        return "staff/inventory";
    }

    @PostMapping("/staff/inventory/{copyId}/condition")
    public String updateCondition(
            @PathVariable int copyId,
            @RequestParam String newStatus,
            RedirectAttributes redirectAttributes) {
        if (!List.of("Damaged", "Available").contains(newStatus)) {
            redirectAttributes.addFlashAttribute("err", "Choose a valid repair or damage action.");
            return "redirect:/staff/inventory";
        }
        if (!supportsDamagedCopies()) {
            redirectAttributes.addFlashAttribute("err",
                "Damaged-copy tracking is unavailable until sql/07_workflow_features.sql is applied.");
            return "redirect:/staff/inventory";
        }
        try {
            String result = transactions.execute(status -> {
                String current = jdbc.queryForObject(
                    "SELECT Status FROM COPY WHERE Copy_ID=? FOR UPDATE", String.class, copyId);
                boolean allowed = "Damaged".equals(newStatus)
                    ? "Available".equals(current) : "Damaged".equals(current);
                if (!allowed) {
                    return "Only an available copy can be marked damaged, and only a damaged copy can be returned to available inventory.";
                }
                if ("Damaged".equals(newStatus) && reservationService.hasReadyHoldForCopy(copyId)) {
                    return "A reservation hold exists for this copy; release the hold before marking it damaged.";
                }
                int changed = jdbc.update(
                    "UPDATE COPY SET Status=? WHERE Copy_ID=? AND Status=?",
                    newStatus, copyId, current);
                return changed == 1 ? null : "Copy status changed concurrently; refresh and retry.";
            });
            redirectAttributes.addFlashAttribute(result == null ? "msg" : "err",
                result == null ? "Copy condition updated." : result);
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err", "Copy condition was not changed; verify the copy ID.");
        }
        return "redirect:/staff/inventory";
    }

    private boolean supportsDamagedCopies() {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.check_constraints " +
            "WHERE constraint_schema=DATABASE() AND constraint_name='chk_copy_status' " +
            "AND check_clause LIKE '%Damaged%'",
            Integer.class);
        return count != null && count > 0;
    }
}
