package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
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

/** Student portal: read-only pages plus one INSERT (reservation). Always filtered by session member. */
@Controller
public class StudentController {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public StudentController(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    private int memberId(HttpSession session) {
        return ((Number) session.getAttribute("memberId")).intValue();
    }

    @GetMapping("/student/dashboard")
    public String dashboard(HttpSession session, Model model) {
        int id = memberId(session);
        model.addAttribute("stats", jdbc.queryForMap(
            "SELECT " +
            " (SELECT COUNT(*) FROM ISSUE_RECORD WHERE Member_ID=? AND Return_Date IS NULL) AS Active_Loans, " +
            " (SELECT COUNT(*) FROM ISSUE_RECORD WHERE Member_ID=? AND Return_Date IS NULL AND Due_Date<CURDATE()) AS Overdue_Loans, " +
            " (SELECT COUNT(*) FROM RESERVATION WHERE Member_ID=? AND Reservation_Status='Active') AS Active_Reservations, " +
            " (SELECT COALESCE(SUM(F.Fine_Amount),0) FROM FINE F JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
            "  WHERE IR.Member_ID=? AND F.Payment_Status='Unpaid') AS Unpaid_Fines",
            id, id, id, id));
        model.addAttribute("upcoming", jdbc.queryForList(
            "SELECT B.Title, IR.Due_Date, DATEDIFF(IR.Due_Date,CURDATE()) AS Days_Until_Due " +
            "FROM ISSUE_RECORD IR JOIN COPY C ON C.Copy_ID=IR.Copy_ID JOIN BOOK B ON B.Book_ID=C.Book_ID " +
            "WHERE IR.Member_ID=? AND IR.Return_Date IS NULL " +
            "ORDER BY IR.Due_Date LIMIT 5", id));
        return "student/dashboard";
    }

    // ---------- My issued books ----------
    @GetMapping("/student/books")
    public String myBooks(HttpSession session, Model model) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT IR.Issue_ID, B.Title, IR.Issue_Date, IR.Due_Date, IR.Return_Date, " +
            "       DATEDIFF(CURDATE(), IR.Due_Date) AS Days_Overdue, " +
            "       CASE WHEN C.Status='Lost' AND IR.Issue_ID=(" +
            "           SELECT IR2.Issue_ID FROM ISSUE_RECORD IR2 WHERE IR2.Copy_ID=IR.Copy_ID " +
            "           ORDER BY IR2.Return_Date DESC, IR2.Issue_Date DESC, IR2.Issue_ID DESC LIMIT 1) " +
            "         THEN 'Lost' WHEN IR.Return_Date IS NULL THEN 'Issued' ELSE 'Returned' END AS Issue_Status " +
            "FROM ISSUE_RECORD IR " +
            "JOIN COPY C ON IR.Copy_ID = C.Copy_ID " +
            "JOIN BOOK B ON C.Book_ID = B.Book_ID " +
            "WHERE IR.Member_ID=? " +
            "ORDER BY (IR.Return_Date IS NULL) DESC, IR.Issue_Date DESC LIMIT 100",
            memberId(session));
        model.addAttribute("rows", rows);
        return "student/books";
    }

    // ---------- My fines ----------
    @GetMapping("/student/fines")
    public String myFines(HttpSession session, Model model) {
        int id = memberId(session);
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT F.Fine_ID, F.Issue_ID, B.Title, F.Days_Late, F.Fine_Amount, F.Payment_Status, F.Payment_Date, " +
            "       CASE WHEN C.Status='Lost' AND IR.Issue_ID=(" +
            "           SELECT IR2.Issue_ID FROM ISSUE_RECORD IR2 WHERE IR2.Copy_ID=IR.Copy_ID " +
            "           ORDER BY IR2.Return_Date DESC, IR2.Issue_Date DESC, IR2.Issue_ID DESC LIMIT 1) " +
            "         THEN 'Lost book fee' ELSE 'Late fine' END AS Fine_Type " +
            "FROM FINE F " +
            "JOIN ISSUE_RECORD IR ON F.Issue_ID = IR.Issue_ID " +
            "JOIN COPY C ON IR.Copy_ID = C.Copy_ID " +
            "JOIN BOOK B ON C.Book_ID = B.Book_ID " +
            "WHERE IR.Member_ID=? ORDER BY F.Fine_ID DESC", id);
        Object unpaid = jdbc.queryForObject(
            "SELECT IFNULL(SUM(F.Fine_Amount),0) FROM FINE F " +
            "JOIN ISSUE_RECORD IR ON F.Issue_ID = IR.Issue_ID " +
            "WHERE IR.Member_ID=? AND F.Payment_Status='Unpaid'", Object.class, id);
        model.addAttribute("rows", rows);
        model.addAttribute("unpaid", unpaid);
        return "student/fines";
    }

    // ---------- Catalog search ----------
    @GetMapping("/student/catalog")
    public String catalog(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) Integer sectionId,
            @RequestParam(required = false) Integer bookTypeId,
            @RequestParam(defaultValue = "1") int page,
            Model model) {
        int currentPage = Math.max(page, 1);
        int pageSize = 20;
        int offset = (currentPage - 1) * pageSize;
        String search = q.trim();
        String like = "%" + search + "%";
        StringBuilder filters = new StringBuilder(
            "WHERE (?='' OR B.Title LIKE ? OR EXISTS (" +
            "SELECT 1 FROM BOOK_AUTHOR BA2 JOIN AUTHOR A2 ON A2.Author_ID=BA2.Author_ID " +
            "WHERE BA2.Book_ID=B.Book_ID AND CONCAT_WS(' ',A2.First_Name,A2.Middle_Name,A2.Last_Name) LIKE ?))");
        List<Object> params = new java.util.ArrayList<>(List.of(search, like, like));
        if (sectionId != null && sectionId > 0) {
            filters.append(" AND B.Section_ID=?");
            params.add(sectionId);
        }
        if (bookTypeId != null && bookTypeId > 0) {
            filters.append(" AND B.Book_Type_ID=?");
            params.add(bookTypeId);
        }
        Integer totalRows = jdbc.queryForObject(
            "SELECT COUNT(*) FROM BOOK B " + filters, Integer.class, params.toArray());
        int total = totalRows == null ? 0 : totalRows;
        int totalPages = Math.max(1, (total + pageSize - 1) / pageSize);
        currentPage = Math.min(currentPage, totalPages);
        offset = (currentPage - 1) * pageSize;
        boolean holdsAvailable = tableExists("RESERVATION_HOLD");
        String onHoldCopies = holdsAvailable
            ? "(SELECT COUNT(*) FROM COPY HC JOIN RESERVATION_HOLD H ON H.Copy_ID=HC.Copy_ID " +
                "JOIN RESERVATION R ON R.Reservation_ID=H.Reservation_ID " +
                "WHERE HC.Book_ID=B.Book_ID AND HC.Status='Available' " +
                "AND H.Hold_Status='Ready' AND H.Expires_At>CURRENT_TIMESTAMP " +
                "AND R.Reservation_Status='Active')"
            : "0";
        String availableCopies = holdsAvailable
            ? "(SELECT COUNT(*) FROM COPY C WHERE C.Book_ID=B.Book_ID AND C.Status='Available' " +
                "AND NOT EXISTS (SELECT 1 FROM RESERVATION_HOLD H JOIN RESERVATION R " +
                "ON R.Reservation_ID=H.Reservation_ID WHERE H.Copy_ID=C.Copy_ID " +
                "AND H.Hold_Status='Ready' AND H.Expires_At>CURRENT_TIMESTAMP " +
                "AND R.Reservation_Status='Active'))"
            : "(SELECT COUNT(*) FROM COPY C WHERE C.Book_ID=B.Book_ID AND C.Status='Available')";
        params.add(pageSize);
        params.add(offset);
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT B.Book_ID, B.Title, S.Section_Name, BT.Type_Name, " +
            "  (SELECT GROUP_CONCAT(CONCAT(A.First_Name,' ',A.Last_Name) ORDER BY A.Author_ID SEPARATOR ', ') " +
            "     FROM BOOK_AUTHOR BA JOIN AUTHOR A ON BA.Author_ID = A.Author_ID " +
            "     WHERE BA.Book_ID = B.Book_ID) AS Authors, " +
            "  " + availableCopies + " AS Available_Copies, " +
            "  " + onHoldCopies + " AS On_Hold_Copies " +
            "FROM BOOK B " +
            "JOIN SECTION S ON B.Section_ID = S.Section_ID " +
            "JOIN BOOK_TYPE BT ON B.Book_Type_ID = BT.Book_Type_ID " +
            filters + " ORDER BY B.Title, B.Book_ID LIMIT ? OFFSET ?", params.toArray());
        model.addAttribute("rows", rows);
        model.addAttribute("q", search);
        model.addAttribute("sections", jdbc.queryForList(
            "SELECT Section_ID, Section_Name FROM SECTION ORDER BY Section_Name"));
        model.addAttribute("bookTypes", jdbc.queryForList(
            "SELECT Book_Type_ID, Type_Name FROM BOOK_TYPE ORDER BY Type_Name"));
        model.addAttribute("sectionId", sectionId);
        model.addAttribute("bookTypeId", bookTypeId);
        model.addAttribute("currentPage", currentPage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("holdsAvailable", holdsAvailable);
        return "student/catalog";
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name=?",
            Integer.class, tableName);
        return count != null && count > 0;
    }

    // ---------- Reserve (INSERT) ----------
    @PostMapping("/student/reserve")
    public String reserve(@RequestParam int bookId, HttpSession session, RedirectAttributes ra) {
        try {
            int currentMemberId = memberId(session);
            Integer position = transactions.execute(status -> {
                jdbc.queryForObject(
                    "SELECT Book_ID FROM BOOK WHERE Book_ID=? FOR UPDATE", Integer.class, bookId);
                jdbc.queryForObject(
                    "SELECT Member_ID FROM MEMBER WHERE Member_ID=? FOR UPDATE", Integer.class, currentMemberId);
                Integer lock = jdbc.queryForObject(
                    "SELECT GET_LOCK('library.reservation-id', 10)", Integer.class);
                if (lock == null || lock != 1) {
                    throw new IllegalStateException("Could not safely allocate a reservation ID. Please retry.");
                }
                try {
                    Integer newId = jdbc.queryForObject(
                        "SELECT IFNULL(MAX(Reservation_ID),0)+1 FROM RESERVATION", Integer.class);
                    if (newId == null) {
                        throw new IllegalStateException("Could not allocate a reservation ID.");
                    }
                    jdbc.update(
                        "INSERT INTO RESERVATION " +
                        "(Reservation_ID, Member_ID, Book_ID, Reservation_Date, Queue_Position, Reservation_Status) " +
                        "VALUES (?,?,?,CURDATE(),1,'Active')",
                        newId, currentMemberId, bookId);
                    return jdbc.queryForObject(
                        "SELECT Queue_Position FROM RESERVATION WHERE Reservation_ID=?",
                        Integer.class, newId);
                } finally {
                    jdbc.queryForObject("SELECT RELEASE_LOCK('library.reservation-id')", Integer.class);
                }
            });
            ra.addFlashAttribute("msg", "Reserved. Your position in the queue: " + position);
            return "redirect:/student/reservations";
        } catch (DataAccessException e) {
            ra.addFlashAttribute("err", e.getMostSpecificCause().getMessage());
            return "redirect:/student/catalog";
        } catch (IllegalStateException e) {
            ra.addFlashAttribute("err", e.getMessage());
            return "redirect:/student/catalog";
        }
    }

    // ---------- My reservations ----------
    @GetMapping("/student/reservations")
    public String myReservations(HttpSession session, Model model) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT R.Reservation_ID, B.Title, R.Reservation_Date, R.Queue_Position, R.Reservation_Status " +
            "FROM RESERVATION R JOIN BOOK B ON R.Book_ID = B.Book_ID " +
            "WHERE R.Member_ID=? ORDER BY R.Reservation_ID DESC", memberId(session));
        model.addAttribute("rows", rows);
        return "student/reservations";
    }
}
