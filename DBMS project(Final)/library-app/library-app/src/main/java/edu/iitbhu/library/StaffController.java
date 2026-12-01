package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Staff portal: issue (INSERT) and return (UPDATE). Business rules live in MySQL triggers. */
@Controller
public class StaffController {

    private static final Logger LOGGER = LoggerFactory.getLogger(StaffController.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final ReservationService reservationService;

    public StaffController(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            ReservationService reservationService) {
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.reservationService = reservationService;
    }

    // ---------- DASHBOARD ----------
    @GetMapping("/staff/dashboard")
    public String dashboard(Model model) {
        boolean damagedCopiesAvailable = supportsDamagedCopies();
        boolean reservationHoldsAvailable = tableExists("RESERVATION_HOLD");
        boolean paymentRecordsAvailable = tableExists("SIMULATED_FINE_PAYMENT");
        String availableCopiesExpression = reservationHoldsAvailable
            ? "(SELECT COUNT(*) FROM COPY C WHERE C.Status='Available' " +
              "AND NOT EXISTS (SELECT 1 FROM RESERVATION_HOLD H " +
              "JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
              "WHERE H.Copy_ID=C.Copy_ID AND H.Hold_Status='Ready' " +
              "AND R.Reservation_Status='Active' AND H.Expires_At>CURRENT_TIMESTAMP))"
            : "(SELECT COUNT(*) FROM COPY WHERE Status='Available')";
        StringBuilder statsQuery = new StringBuilder(
            "SELECT " +
            "  (SELECT COUNT(*) FROM BOOK) AS Total_Book_Titles, " +
            "  (SELECT COUNT(*) FROM COPY) AS Total_Copies, " +
            "  " + availableCopiesExpression + " AS Available_Copies, " +
            "  (SELECT COUNT(*) FROM COPY WHERE Status='Issued') AS Issued_Copies, " +
            "  (SELECT COUNT(*) FROM COPY WHERE Status='Lost') AS Lost_Copies, " +
            "  (SELECT COUNT(*) FROM ISSUE_RECORD WHERE Return_Date IS NULL) AS Active_Loans, " +
            "  (SELECT COUNT(*) FROM ISSUE_RECORD WHERE Return_Date IS NULL AND Due_Date < CURDATE()) AS Overdue_Loans, " +
            "  (SELECT COUNT(*) FROM RESERVATION WHERE Reservation_Status='Active') AS Active_Reservations, " +
            "  (SELECT COALESCE(SUM(Fine_Amount),0) FROM FINE WHERE Payment_Status='Unpaid') AS Outstanding_Fines, " +
            "  (SELECT COUNT(*) FROM FINE WHERE Payment_Status='Paid') AS Paid_Fine_Count");
        if (damagedCopiesAvailable) {
            statsQuery.append(", (SELECT COUNT(*) FROM COPY WHERE Status='Damaged') AS Damaged_Copies");
        }
        if (reservationHoldsAvailable) {
            statsQuery.append(
                ", (SELECT COUNT(DISTINCT H.Reservation_ID) FROM RESERVATION_HOLD H " +
                "JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
                "WHERE H.Hold_Status='Ready' AND H.Expires_At>CURRENT_TIMESTAMP " +
                "AND R.Reservation_Status='Active') AS Awaiting_Collection");
        }
        if (paymentRecordsAvailable) {
            statsQuery.append(
                ", (SELECT COUNT(*) FROM SIMULATED_FINE_PAYMENT) AS Recorded_Payment_Count, " +
                "(SELECT COALESCE(SUM(Amount),0) FROM SIMULATED_FINE_PAYMENT) AS Recorded_Payment_Amount");
        }
        Map<String, Object> stats = jdbc.queryForMap(statsQuery.toString());
        model.addAttribute("damagedCopiesAvailable", damagedCopiesAvailable);
        model.addAttribute("reservationHoldsAvailable", reservationHoldsAvailable);
        model.addAttribute("paymentRecordsAvailable", paymentRecordsAvailable);
        Integer receiptTableCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, "ACQUISITION_RECEIPT");
        String receiptActivity = receiptTableCount != null && receiptTableCount > 0
            ? "  UNION ALL " +
              "  SELECT 'Receipt', AR.Received_At, AR.Receipt_ID, " +
              "         CONCAT(AR.Quantity_Received, ' copy/copies received for ', B.Title) " +
              "  FROM ACQUISITION_RECEIPT AR JOIN ACQUISITION AC ON AR.Acquisition_ID=AC.Acquisition_ID " +
              "  JOIN BOOK B ON AC.Book_ID=B.Book_ID"
            : "";
        List<Map<String, Object>> activity = jdbc.queryForList(
            "SELECT Activity_Type, Activity_Date, Activity_ID, Details " +
            "FROM (" +
            "  SELECT 'Issue' AS Activity_Type, IR.Issue_Date AS Activity_Date, IR.Issue_ID AS Activity_ID, " +
            "         CONCAT(B.Title, ' - member ', IR.Member_ID) AS Details " +
            "  FROM ISSUE_RECORD IR JOIN COPY C ON IR.Copy_ID=C.Copy_ID JOIN BOOK B ON C.Book_ID=B.Book_ID " +
            "  UNION ALL " +
            "  SELECT CASE WHEN C.Status='Lost' THEN 'Lost / closed loan' ELSE 'Return' END, " +
            "         IR.Return_Date, IR.Issue_ID, CONCAT(B.Title, ' - member ', IR.Member_ID) " +
            "  FROM ISSUE_RECORD IR JOIN COPY C ON IR.Copy_ID=C.Copy_ID JOIN BOOK B ON C.Book_ID=B.Book_ID " +
            "  WHERE IR.Return_Date IS NOT NULL " +
            "  UNION ALL " +
            "  SELECT 'Acquisition', AC.Order_Date, AC.Acquisition_ID, " +
            "         CONCAT(AC.Quantity, ' copy/copies of ', B.Title, ' from ', " +
            "                V.First_Name, ' ', V.Last_Name) " +
            "  FROM ACQUISITION AC JOIN BOOK B ON AC.Book_ID=B.Book_ID " +
            "  JOIN VENDOR V ON AC.Vendor_ID=V.Vendor_ID" +
            receiptActivity +
            ") Recent_Activity " +
            "ORDER BY Activity_Date DESC, Activity_ID DESC LIMIT 15");
        model.addAttribute("stats", stats);
        model.addAttribute("activity", activity);
        return "staff/dashboard";
    }

    // ---------- ISSUE ----------
    @GetMapping("/staff/issue")
    public String issueForm(@RequestParam(required = false) String q, Model model) {
        String search = q == null ? "" : q.trim();
        String searchClause = search.isEmpty()
            ? ""
            : "WHERE CAST(IR.Issue_ID AS CHAR) LIKE ? " +
              "OR CAST(IR.Member_ID AS CHAR) LIKE ? " +
              "OR CONCAT_WS(' ', M.First_Name, M.Last_Name) LIKE ? " +
              "OR B.Title LIKE ? ";
        String sql = "SELECT IR.Issue_ID, IR.Member_ID, CONCAT(M.First_Name,' ',M.Last_Name) AS Member_Name, " +
            "       B.Title, IR.Issue_Date, IR.Due_Date, IR.Return_Date " +
            "FROM ISSUE_RECORD IR " +
            "JOIN MEMBER M ON IR.Member_ID = M.Member_ID " +
            "JOIN COPY C ON IR.Copy_ID = C.Copy_ID " +
            "JOIN BOOK B ON C.Book_ID = B.Book_ID " +
            searchClause +
            "ORDER BY IR.Issue_ID DESC LIMIT " + (search.isEmpty() ? "10" : "200");
        List<Map<String, Object>> recent = search.isEmpty()
            ? jdbc.queryForList(sql)
            : jdbc.queryForList(sql, "%" + search + "%", "%" + search + "%",
                "%" + search + "%", "%" + search + "%");
        model.addAttribute("recent", recent);
        model.addAttribute("q", search);
        return "staff/issue";
    }

    @PostMapping("/staff/issue")
    public String issue(@RequestParam int memberId, @RequestParam int copyId,
                        HttpSession session, RedirectAttributes ra) {
        try {
            Integer newId = transactionTemplate.execute(status -> {
                Map<String, Object> copyIdentity = jdbc.queryForMap(
                    "SELECT Book_ID FROM COPY WHERE Copy_ID=?", copyId);
                int bookId = ((Number) copyIdentity.get("Book_ID")).intValue();
                jdbc.queryForObject(
                    "SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject(
                    "SELECT Member_ID FROM MEMBER WHERE Member_ID=? FOR UPDATE", Integer.class, memberId);
                Map<String, Object> copy = jdbc.queryForMap(
                    "SELECT Copy_ID, Status FROM COPY WHERE Copy_ID=? FOR UPDATE", copyId);
                if (!"Available".equals(copy.get("Status"))) {
                    throw new IllegalArgumentException("Cannot issue: Physical copy is not available.");
                }
                Map<String, Object> loanDetails = jdbc.queryForMap(
                    "SELECT MC.Loan_Period, MC.Category_Name, BT.Type_Name " +
                    "FROM MEMBER M " +
                    "JOIN MEMBER_CATEGORY MC ON M.Category_ID=MC.Category_ID " +
                    "JOIN COPY C ON C.Copy_ID=? " +
                    "JOIN BOOK B ON C.Book_ID=B.Book_ID " +
                    "JOIN BOOK_TYPE BT ON B.Book_Type_ID=BT.Book_Type_ID " +
                    "WHERE M.Member_ID=?",
                    copyId, memberId);
                boolean referenceBook = "Reference".equalsIgnoreCase((String) loanDetails.get("Type_Name"));
                if (referenceBook && !"Faculty".equalsIgnoreCase((String) loanDetails.get("Category_Name"))) {
                    throw new IllegalArgumentException(
                        "Cannot issue: Reference books are reserved for faculty members.");
                }
                int loanPeriod = referenceBook ? 1 : ((Number) loanDetails.get("Loan_Period")).intValue();
                Integer lockAcquired = jdbc.queryForObject(
                    "SELECT GET_LOCK('library.issue-id', 10)", Integer.class);
                if (lockAcquired == null || lockAcquired != 1) {
                    throw new IllegalStateException("Could not safely allocate an issue ID. Please retry.");
                }
                try {
                    Integer nextId = jdbc.queryForObject(
                        "SELECT IFNULL(MAX(Issue_ID),0)+1 FROM ISSUE_RECORD", Integer.class);
                    if (nextId == null) {
                        throw new IllegalStateException("Could not allocate an issue ID.");
                    }
                    int employeeId = ((Number) session.getAttribute("employeeId")).intValue();
                    reservationService.validatePickupMember(memberId, copyId);
                    jdbc.update(
                        "INSERT INTO ISSUE_RECORD (Issue_ID, Member_ID, Copy_ID, Employee_ID, Issue_Date, Due_Date, Return_Date) " +
                        "VALUES (?,?,?,?,CURDATE(),DATE_ADD(CURDATE(), INTERVAL ? DAY),NULL)",
                        nextId, memberId, copyId, employeeId, loanPeriod);
                    reservationService.completePickupIfHeld(memberId, copyId, nextId);
                    return nextId;
                } finally {
                    jdbc.queryForObject("SELECT RELEASE_LOCK('library.issue-id')", Integer.class);
                }
            });
            ra.addFlashAttribute("msg", "Book issued successfully. Issue ID = " + newId);
        } catch (EmptyResultDataAccessException e) {
            ra.addFlashAttribute("err", "Member ID " + memberId + " or copy ID " + copyId + " does not exist.");
        } catch (DataAccessException e) {
            ra.addFlashAttribute("err", e.getMostSpecificCause().getMessage());
        } catch (IllegalArgumentException | IllegalStateException e) {
            ra.addFlashAttribute("err", e.getMessage());
        }
        return "redirect:/staff/issue";
    }

    // ---------- RETURN ----------
    @GetMapping("/staff/return")
    public String returnForm(Model model) {
        List<Map<String, Object>> open = jdbc.queryForList(
            "SELECT IR.Issue_ID, IR.Member_ID, CONCAT(M.First_Name,' ',M.Last_Name) AS Member_Name, " +
            "       B.Title, IR.Issue_Date, IR.Due_Date, DATEDIFF(CURDATE(), IR.Due_Date) AS Days_Overdue " +
            "FROM ISSUE_RECORD IR " +
            "JOIN MEMBER M ON IR.Member_ID = M.Member_ID " +
            "JOIN COPY C ON IR.Copy_ID = C.Copy_ID " +
            "JOIN BOOK B ON C.Book_ID = B.Book_ID " +
            "WHERE IR.Return_Date IS NULL AND C.Status='Issued' " +
            "ORDER BY IR.Due_Date LIMIT 25");
        model.addAttribute("open", open);
        model.addAttribute("renewalSchemaAvailable", tableExists("ISSUE_RENEWAL"));
        return "staff/return";
    }

    @PostMapping("/staff/return")
    public String doReturn(@RequestParam int issueId, RedirectAttributes ra) {
        record ReturnResult(int rows, int copyId) {
        }
        try {
            // The AFTER UPDATE trigger frees the copy and inserts the fine (Rs 1/day) if late.
            ReturnResult result = transactionTemplate.execute(status -> {
                Integer copyId = jdbc.queryForObject(
                    "SELECT Copy_ID FROM ISSUE_RECORD WHERE Issue_ID=? AND Return_Date IS NULL",
                    Integer.class, issueId);
                Integer bookId = jdbc.queryForObject(
                    "SELECT Book_ID FROM COPY WHERE Copy_ID=?", Integer.class, copyId);
                jdbc.queryForObject("SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject("SELECT Copy_ID FROM COPY WHERE Copy_ID=? FOR UPDATE", Integer.class, copyId);
                jdbc.queryForObject(
                    "SELECT Issue_ID FROM ISSUE_RECORD WHERE Issue_ID=? AND Return_Date IS NULL FOR UPDATE",
                    Integer.class, issueId);
                int rows = jdbc.update(
                    "UPDATE ISSUE_RECORD SET Return_Date=CURDATE() WHERE Issue_ID=? AND Return_Date IS NULL",
                    issueId);
                return new ReturnResult(rows, copyId);
            });
            if (result != null && result.rows() == 1) {
                try {
                    reservationService.allocateAvailableCopy(result.copyId());
                } catch (DataAccessException e) {
                    LOGGER.warn("Issue {} was returned, but the reservation hold could not be allocated.",
                        issueId, e);
                    ra.addFlashAttribute("err",
                        "The book was returned, but no reservation hold could be created. Check migrations and retry.");
                }
                List<Map<String, Object>> fine = jdbc.queryForList(
                    "SELECT Days_Late, Fine_Amount FROM FINE WHERE Issue_ID=?", issueId);
                if (fine.isEmpty()) {
                    ra.addFlashAttribute("msg", "Issue " + issueId + " returned on time. No fine.");
                } else {
                    ra.addFlashAttribute("msg", "Issue " + issueId + " returned "
                        + fine.get(0).get("Days_Late") + " day(s) late. Fine charged: Rs "
                        + fine.get(0).get("Fine_Amount"));
                }
            } else {
                ra.addFlashAttribute("err", "No unreturned issue found with Issue ID " + issueId + ".");
            }
        } catch (EmptyResultDataAccessException e) {
            ra.addFlashAttribute("err", "No unreturned issue found with Issue ID " + issueId + ".");
        } catch (DataAccessException e) {
            ra.addFlashAttribute("err", e.getMostSpecificCause().getMessage());
        }
        return "redirect:/staff/return";
    }

    @PostMapping("/staff/renew")
    public String renewIssue(
            @RequestParam int issueId,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        try {
            if (!tableExists("ISSUE_RENEWAL")) {
                throw new IllegalStateException(
                    "Renewals are not enabled until sql/07_workflow_features.sql is applied.");
            }
            Integer employeeId = session.getAttribute("employeeId") instanceof Number id
                ? id.intValue() : null;
            if (employeeId == null) {
                throw new IllegalStateException("The signed-in staff account is not linked to a staff record.");
            }
            LocalDate newDueDate = transactionTemplate.execute(status -> {
                Map<String, Object> identity = jdbc.queryForMap(
                    "SELECT C.Book_ID, C.Copy_ID " +
                    "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
                    "WHERE IR.Issue_ID=?",
                    issueId);
                int bookId = ((Number) identity.get("Book_ID")).intValue();
                int copyId = ((Number) identity.get("Copy_ID")).intValue();
                jdbc.queryForObject(
                    "SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject(
                    "SELECT Copy_ID FROM COPY WHERE Copy_ID=? FOR UPDATE", Integer.class, copyId);
                jdbc.queryForObject(
                    "SELECT Issue_ID FROM ISSUE_RECORD WHERE Issue_ID=? FOR UPDATE",
                    Integer.class, issueId);
                Map<String, Object> loan = jdbc.queryForMap(
                    "SELECT IR.Due_Date, IR.Return_Date, C.Copy_ID, C.Status AS Copy_Status, " +
                    "B.Book_ID, BT.Type_Name, MC.Loan_Period " +
                    "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
                    "JOIN BOOK B ON B.Book_ID=C.Book_ID " +
                    "JOIN BOOK_TYPE BT ON BT.Book_Type_ID=B.Book_Type_ID " +
                    "JOIN MEMBER M ON M.Member_ID=IR.Member_ID " +
                    "JOIN MEMBER_CATEGORY MC ON MC.Category_ID=M.Category_ID " +
                    "WHERE IR.Issue_ID=?",
                    issueId);
                LocalDate dueDate = ((java.sql.Date) loan.get("Due_Date")).toLocalDate();
                if (loan.get("Return_Date") != null || !"Issued".equals(loan.get("Copy_Status"))) {
                    throw new IllegalArgumentException("Only a currently issued book can be renewed.");
                }
                if (dueDate.isBefore(LocalDate.now())) {
                    throw new IllegalArgumentException("Overdue books cannot be renewed.");
                }
                Integer renewals = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ISSUE_RENEWAL WHERE Issue_ID=?", Integer.class, issueId);
                if (renewals != null && renewals > 0) {
                    throw new IllegalArgumentException("This loan has already used its one allowed renewal.");
                }
                Integer reservations = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM RESERVATION WHERE Book_ID=? AND Reservation_Status='Active'",
                    Integer.class, bookId);
                if (reservations != null && reservations > 0) {
                    throw new IllegalArgumentException("This book has an active reservation and cannot be renewed.");
                }
                int period = "Reference".equalsIgnoreCase((String) loan.get("Type_Name"))
                    ? 1 : ((Number) loan.get("Loan_Period")).intValue();
                int changed = jdbc.update(
                    "UPDATE ISSUE_RECORD SET Due_Date=DATE_ADD(Due_Date, INTERVAL ? DAY) " +
                    "WHERE Issue_ID=? AND Return_Date IS NULL",
                    period, issueId);
                if (changed != 1) {
                    throw new IllegalStateException("The loan changed while renewal was being processed.");
                }
                LocalDate updatedDue = dueDate.plusDays(period);
                jdbc.update(
                    "INSERT INTO ISSUE_RENEWAL (Issue_ID, Employee_ID, Previous_Due_Date, New_Due_Date) " +
                    "VALUES (?,?,?,?)",
                    issueId, employeeId, dueDate, updatedDue);
                return updatedDue;
            });
            redirectAttributes.addFlashAttribute("msg",
                "Issue " + issueId + " renewed once. New due date: " + newDueDate + ".");
        } catch (EmptyResultDataAccessException e) {
            redirectAttributes.addFlashAttribute("err", "No active issue found with that ID.");
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "Renewal was not saved. Check the workflow migration and try again.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
        }
        return "redirect:/staff/return";
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, tableName);
        return count != null && count > 0;
    }

    private boolean supportsDamagedCopies() {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.check_constraints " +
            "WHERE constraint_schema=DATABASE() AND constraint_name='chk_copy_status' " +
            "AND check_clause LIKE '%Damaged%'",
            Integer.class);
        return count != null && count > 0;
    }

    @PostMapping("/staff/lost")
    public String declareLost(@RequestParam int issueId, RedirectAttributes ra) {
        try {
            BigDecimal fee = transactionTemplate.execute(status -> {
                Map<String, Object> identity = jdbc.queryForMap(
                    "SELECT IR.Copy_ID, C.Book_ID " +
                    "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
                    "WHERE IR.Issue_ID=? AND IR.Return_Date IS NULL",
                    issueId);
                int copyId = ((Number) identity.get("Copy_ID")).intValue();
                int bookId = ((Number) identity.get("Book_ID")).intValue();

                jdbc.queryForObject(
                    "SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject(
                    "SELECT Copy_ID FROM COPY WHERE Copy_ID=? FOR UPDATE", Integer.class, copyId);
                jdbc.queryForObject(
                    "SELECT Issue_ID FROM ISSUE_RECORD WHERE Issue_ID=? AND Return_Date IS NULL FOR UPDATE",
                    Integer.class, issueId);
                Map<String, Object> issue = jdbc.queryForMap(
                    "SELECT IR.Copy_ID, C.Status " +
                    "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID " +
                    "WHERE IR.Issue_ID=? AND IR.Return_Date IS NULL",
                    issueId);

                if (!"Issued".equals(issue.get("Status"))) {
                    return null;
                }
                if (reservationService.hasReadyHoldForCopy(copyId)) {
                    throw new IllegalStateException(
                        "A reservation hold exists for this copy; release the hold before declaring it lost.");
                }

                int copyChanged = jdbc.update(
                    "UPDATE COPY SET Status='Lost' WHERE Copy_ID=? AND Status='Issued'", copyId);
                if (copyChanged != 1) {
                    throw new IllegalStateException("The copy is no longer marked as issued.");
                }

                int issueChanged = jdbc.update(
                    "UPDATE ISSUE_RECORD SET Return_Date=CURDATE() " +
                    "WHERE Issue_ID=? AND Return_Date IS NULL", issueId);
                if (issueChanged != 1) {
                    throw new IllegalStateException("The issue record is no longer open.");
                }

                return jdbc.queryForObject(
                    "SELECT Fine_Amount FROM FINE WHERE Issue_ID=?", BigDecimal.class, issueId);
            });

            if (fee == null) {
                ra.addFlashAttribute("err", "No currently issued copy found for Issue ID " + issueId + ".");
            } else {
                ra.addFlashAttribute("msg", "Issue " + issueId + " declared lost. Lost-book fee: Rs " + fee);
            }
        } catch (EmptyResultDataAccessException e) {
            ra.addFlashAttribute("err", "No currently issued copy found for Issue ID " + issueId + ".");
        } catch (DataAccessException e) {
            ra.addFlashAttribute("err", e.getMostSpecificCause().getMessage());
        } catch (IllegalStateException e) {
            ra.addFlashAttribute("err", e.getMessage());
        }
        return "redirect:/staff/return";
    }
}
