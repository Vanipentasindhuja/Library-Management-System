package edu.iitbhu.library;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
public class StaffMembersController {

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public StaffMembersController(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @GetMapping("/staff/members")
    public String members(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "1") int page,
            Model model) {
        String search = q.trim();
        int size = 25;
        String filter = " WHERE (?='' OR CONCAT_WS(' ',M.Member_ID,M.First_Name,M.Middle_Name,M.Last_Name," +
            "MC.Category_Name,M.Borrowing_Status,S.Roll_Number) LIKE ?)";
        Object[] args = {search, "%" + search + "%"};
        Integer rowCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM MEMBER M JOIN MEMBER_CATEGORY MC ON MC.Category_ID=M.Category_ID " +
            "LEFT JOIN STUDENT S ON S.Member_ID=M.Member_ID" + filter,
            Integer.class, args);
        int total = rowCount == null ? 0 : rowCount;
        int pages = Math.max(1, (total + size - 1) / size);
        int currentPage = Math.min(Math.max(page, 1), pages);
        int offset = (currentPage - 1) * size;
        List<Object> queryArgs = new ArrayList<>(List.of(args));
        queryArgs.add(size);
        queryArgs.add(offset);
        model.addAttribute("members", jdbc.queryForList(
            "SELECT M.Member_ID, M.First_Name, M.Middle_Name, M.Last_Name, M.Borrowing_Status, " +
            "MC.Category_Name, S.Roll_Number, S.Department, " +
            "(SELECT UA.Username FROM USER_ACCOUNT UA " +
            " WHERE UA.Member_ID=M.Member_ID AND UA.Role='student' LIMIT 1) AS Account_Username, " +
            "(SELECT GROUP_CONCAT(P.Phone_Number ORDER BY P.Phone_Number SEPARATOR ', ') " +
            " FROM MEMBER_PHONE P WHERE P.Member_ID=M.Member_ID) AS Phones, " +
            "(SELECT GROUP_CONCAT(E.Email ORDER BY E.Email SEPARATOR ', ') " +
            " FROM MEMBER_EMAIL E WHERE E.Member_ID=M.Member_ID) AS Emails " +
            "FROM MEMBER M JOIN MEMBER_CATEGORY MC ON MC.Category_ID=M.Category_ID " +
            "LEFT JOIN STUDENT S ON S.Member_ID=M.Member_ID" + filter +
            " ORDER BY M.Member_ID LIMIT ? OFFSET ?", queryArgs.toArray()));
        model.addAttribute("categories", jdbc.queryForList(
            "SELECT Category_ID, Category_Name FROM MEMBER_CATEGORY ORDER BY Category_Name"));
        model.addAttribute("q", search);
        model.addAttribute("currentPage", currentPage);
        model.addAttribute("totalPages", pages);
        return "staff/members";
    }

    @PostMapping("/staff/members")
    public String addMember(
            @RequestParam int memberId,
            @RequestParam String firstName,
            @RequestParam(required = false) String middleName,
            @RequestParam String lastName,
            @RequestParam int categoryId,
            @RequestParam(required = false) String rollNumber,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String caste,
            @RequestParam(required = false) String phones,
            @RequestParam(required = false) String emails,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String password,
            RedirectAttributes redirectAttributes) {
        String error = validateMember(memberId, firstName, middleName, lastName, rollNumber,
            department, caste, phones, emails, username, password);
        if (error != null) {
            redirectAttributes.addFlashAttribute("err", error);
            return "redirect:/staff/members";
        }
        try {
            transactions.executeWithoutResult(status -> {
                Map<String, Object> category = jdbc.queryForMap(
                    "SELECT Category_Name FROM MEMBER_CATEGORY WHERE Category_ID=?",
                    categoryId);
                boolean student = "Student".equalsIgnoreCase((String) category.get("Category_Name"));
                if (student && (blank(rollNumber) || blank(department) || blank(caste))) {
                    throw new IllegalArgumentException(
                        "Student members require a roll number, department, and valid caste.");
                }
                if (!student && (!blank(rollNumber) || !blank(department) || !blank(caste))) {
                    throw new IllegalArgumentException(
                        "Roll number, department, and caste are only applicable to Student members.");
                }
                if (jdbc.queryForObject(
                        "SELECT COUNT(*) FROM MEMBER WHERE Member_ID=?", Integer.class, memberId) != 0) {
                    throw new IllegalArgumentException(
                        "Member ID already exists. Use the existing record instead of creating a duplicate.");
                }
                jdbc.update(
                    "INSERT INTO MEMBER (Member_ID, First_Name, Middle_Name, Last_Name, Category_ID, Borrowing_Status) " +
                    "VALUES (?,?,?,?,?,'Active')",
                    memberId, firstName.trim(), emptyToNull(middleName), lastName.trim(), categoryId);
                if (student) {
                    jdbc.update(
                        "INSERT INTO STUDENT (Member_ID, Roll_Number, Department, Caste) VALUES (?,?,?,?)",
                        memberId, rollNumber.trim(), department.trim(), caste.trim());
                }
                for (String phone : split(phones)) {
                    jdbc.update("INSERT INTO MEMBER_PHONE (Member_ID, Phone_Number) VALUES (?,?)",
                        memberId, phone);
                }
                for (String email : split(emails)) {
                    jdbc.update("INSERT INTO MEMBER_EMAIL (Member_ID, Email) VALUES (?,?)",
                        memberId, email);
                }
                if (!blank(username)) {
                    jdbc.update(
                        "INSERT INTO USER_ACCOUNT (Username, Password_Hash, Role, Member_ID, Employee_ID) " +
                        "VALUES (?,?, 'student', ?, NULL)",
                        username.trim(), passwordEncoder.encode(password), memberId);
                }
            });
            redirectAttributes.addFlashAttribute("msg", "Member " + memberId + " was added.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "Member was not saved. Verify the manually assigned ID, category, contacts, and account username; no partial member was committed.");
        }
        return "redirect:/staff/members";
    }

    @PostMapping("/staff/members/{memberId}/account")
    public String updateMemberAccount(
            @PathVariable int memberId,
            @RequestParam String username,
            @RequestParam(required = false) String newPassword,
            RedirectAttributes redirectAttributes) {
        String normalizedUsername = username.trim();
        if (memberId <= 0 || normalizedUsername.isBlank() || normalizedUsername.length() > 50
                || !blank(newPassword)
                    && (newPassword.length() < 8
                        || newPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)) {
            redirectAttributes.addFlashAttribute("err",
                "Enter a valid username (at most 50 characters) and, if changing the password, use 8 to 72 UTF-8 bytes.");
            return "redirect:/staff/members";
        }
        try {
            transactions.executeWithoutResult(status -> {
                List<Map<String, Object>> accounts = jdbc.queryForList(
                    "SELECT Username FROM USER_ACCOUNT " +
                    "WHERE Member_ID=? AND Role='student' FOR UPDATE",
                    memberId);
                if (accounts.isEmpty()) {
                    throw new IllegalArgumentException(
                        "This member has no borrower login. Use Create login for an existing borrower.");
                }
                Integer duplicate = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM USER_ACCOUNT WHERE Username=? AND Member_ID<>?",
                    Integer.class, normalizedUsername, memberId);
                if (duplicate != null && duplicate > 0) {
                    throw new IllegalArgumentException("That username is already in use.");
                }
                if (blank(newPassword)) {
                    jdbc.update(
                        "UPDATE USER_ACCOUNT SET Username=? WHERE Member_ID=? AND Role='student'",
                        normalizedUsername, memberId);
                } else {
                    jdbc.update(
                        "UPDATE USER_ACCOUNT SET Username=?, Password_Hash=? " +
                        "WHERE Member_ID=? AND Role='student'",
                        normalizedUsername, passwordEncoder.encode(newPassword), memberId);
                }
            });
            redirectAttributes.addFlashAttribute("msg",
                "Borrower login credentials updated for member " + memberId + ".");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "Member login credentials were not updated. Check the username and try again.");
        }
        return "redirect:/staff/members";
    }

    @PostMapping("/staff/members/account")
    public String addMemberAccount(
            @RequestParam int memberId,
            @RequestParam String username,
            @RequestParam String password,
            RedirectAttributes redirectAttributes) {
        String normalizedUsername = username.trim();
        if (memberId <= 0 || normalizedUsername.isBlank() || normalizedUsername.length() > 50
                || !validPassword(password)) {
            redirectAttributes.addFlashAttribute("err",
                "Enter a valid existing member ID, username (at most 50 characters), and password (8 to 72 UTF-8 bytes).");
            return "redirect:/staff/members";
        }
        try {
            transactions.executeWithoutResult(status -> {
                jdbc.queryForObject(
                    "SELECT Member_ID FROM MEMBER WHERE Member_ID=? FOR UPDATE",
                    Integer.class, memberId);
                Integer existing = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM USER_ACCOUNT WHERE Member_ID=? OR Username=?",
                    Integer.class, memberId, normalizedUsername);
                if (existing != null && existing > 0) {
                    throw new IllegalArgumentException(
                        "This member already has a login, or that username is already in use.");
                }
                jdbc.update(
                    "INSERT INTO USER_ACCOUNT (Username, Password_Hash, Role, Member_ID, Employee_ID) " +
                    "VALUES (?,?,'student',?,NULL)",
                    normalizedUsername, passwordEncoder.encode(password), memberId);
            });
            redirectAttributes.addFlashAttribute("msg",
                "Borrower login created for member " + memberId + ".");
        } catch (EmptyResultDataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "No existing member record was found; no login was created.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "The borrower login was not created. Verify the member ID and username; no partial account was committed.");
        }
        return "redirect:/staff/members";
    }

    @PostMapping("/staff/members/{memberId}/status")
    public String updateStatus(
            @PathVariable int memberId,
            @RequestParam String borrowingStatus,
            RedirectAttributes redirectAttributes) {
        if (!List.of("Active", "Restricted", "Withdrawn").contains(borrowingStatus)) {
            redirectAttributes.addFlashAttribute("err", "Choose a valid borrowing status.");
            return "redirect:/staff/members";
        }
        int changed = jdbc.update(
            "UPDATE MEMBER SET Borrowing_Status=? WHERE Member_ID=?", borrowingStatus, memberId);
        redirectAttributes.addFlashAttribute(changed == 1 ? "msg" : "err",
            changed == 1 ? "Member status updated." : "Member record was not found.");
        return "redirect:/staff/members";
    }

    private String validateMember(
            int memberId, String first, String middle, String last, String roll, String department,
            String caste, String phones, String emails, String username, String password) {
        if (memberId <= 0 || blank(first) || first.trim().length() > 50
                || blank(last) || last.trim().length() > 50
                || (middle != null && middle.trim().length() > 50)) {
            return "Enter a positive staff-assigned member ID and valid first and last names.";
        }
        if (roll != null && roll.trim().length() > 30
                || department != null && department.trim().length() > 100) {
            return "Student roll number or department exceeds its allowed length.";
        }
        if (!blank(caste) && !List.of("SC", "ST", "General", "OBC", "EWS").contains(caste.trim())) {
            return "Choose a caste value allowed by the member schema.";
        }
        if (!validContacts(phones, emails)) {
            return "Check phone number and email formats, lengths, and duplicates.";
        }
        if (!blank(username) && (username.trim().length() > 50 || !validPassword(password))) {
            return "A borrower account needs a username of at most 50 characters and a password of 8 to 72 UTF-8 bytes.";
        }
        if (blank(username) && !blank(password)) {
            return "Provide both username and password to create a borrower login.";
        }
        return null;
    }

    private boolean validContacts(String phones, String emails) {
        for (String phone : split(phones)) {
            if (!phone.matches("[0-9+() .-]{3,20}")) {
                return false;
            }
        }
        for (String email : split(emails)) {
            if (email.length() > 150 || !EMAIL.matcher(email).matches()) {
                return false;
            }
        }
        return true;
    }

    private List<String> split(String values) {
        if (blank(values)) {
            return List.of();
        }
        return java.util.Arrays.stream(values.split(","))
            .map(String::trim).filter(value -> !value.isEmpty()).distinct().toList();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private boolean validPassword(String value) {
        return value != null && value.length() >= 8
            && value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72;
    }

    private String emptyToNull(String value) {
        return blank(value) ? null : value.trim();
    }
}
