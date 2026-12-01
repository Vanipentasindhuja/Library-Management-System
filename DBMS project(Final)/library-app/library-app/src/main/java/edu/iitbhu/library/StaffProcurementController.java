package edu.iitbhu.library;

import jakarta.servlet.http.HttpSession;
import java.sql.Statement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.format.annotation.DateTimeFormat;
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
public class StaffProcurementController {

    private static final Logger LOGGER = LoggerFactory.getLogger(StaffProcurementController.class);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+() .-]{3,20}$");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;

    public StaffProcurementController(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @GetMapping("/staff/acquisitions")
    public String acquisitions(
            @RequestParam(required = false) Integer acquisitionId,
            @RequestParam(required = false) Integer vendorId,
            @RequestParam(required = false) String bookTitle,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            Model model) {
        boolean receiptSchemaAvailable = hasReceiptSchema();
        boolean invalidDateRange = fromDate != null && toDate != null && fromDate.isAfter(toDate);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> parameters = new ArrayList<>();
        if (acquisitionId != null) {
            where.append(" AND AC.Acquisition_ID=?");
            parameters.add(acquisitionId);
        }
        if (vendorId != null) {
            where.append(" AND AC.Vendor_ID=?");
            parameters.add(vendorId);
        }
        if (bookTitle != null && !bookTitle.isBlank()) {
            where.append(" AND B.Title LIKE ?");
            parameters.add("%" + bookTitle.trim() + "%");
        }
        appendDateFilters(where, parameters, "AC.Order_Date", fromDate, toDate);

        String receivedQuantityExpression = receiptSchemaAvailable
            ? "COALESCE((SELECT SUM(AR.Quantity_Received) FROM ACQUISITION_RECEIPT AR " +
                "WHERE AR.Acquisition_ID=AC.Acquisition_ID),0)"
            : "0";
        model.addAttribute("acquisitions", invalidDateRange ? List.of() : jdbc.queryForList(
            "SELECT AC.Acquisition_ID, AC.Order_Date, AC.Quantity, AC.Purchase_Price, " +
            "       AC.Purchase_Price * AC.Quantity AS Total_Purchase_Price, " +
            "       " + receivedQuantityExpression + " AS Quantity_Received, " +
            "       AC.Quantity-" + receivedQuantityExpression + " AS Quantity_Outstanding, " +
            "       B.Book_ID, B.Title, V.Vendor_ID, CONCAT(V.First_Name,' ',V.Last_Name) AS Vendor_Name, " +
            "       S.Employee_ID, CONCAT(S.First_Name,' ',S.Last_Name) AS Staff_Name " +
            "FROM ACQUISITION AC " +
            "JOIN BOOK B ON B.Book_ID=AC.Book_ID " +
            "JOIN VENDOR V ON V.Vendor_ID=AC.Vendor_ID " +
            "JOIN LIBRARY_STAFF S ON S.Employee_ID=AC.Employee_ID" +
            where + " ORDER BY AC.Order_Date DESC, AC.Acquisition_ID DESC LIMIT 200",
            parameters.toArray()));
        model.addAttribute("books", jdbc.queryForList(
            "SELECT Book_ID, Title FROM BOOK ORDER BY Title"));
        model.addAttribute("vendors", jdbc.queryForList(
            "SELECT Vendor_ID, First_Name, Last_Name FROM VENDOR ORDER BY Last_Name, First_Name"));
        model.addAttribute("expenditureByVendor",
            invalidDateRange ? List.of() : expenditureByVendor(fromDate, toDate, vendorId));
        model.addAttribute("acquisitionId", acquisitionId);
        model.addAttribute("vendorId", vendorId);
        model.addAttribute("bookTitle", bookTitle);
        model.addAttribute("fromDate", fromDate);
        model.addAttribute("toDate", toDate);
        model.addAttribute("receiptSchemaAvailable", receiptSchemaAvailable);
        if (invalidDateRange) {
            model.addAttribute("err", "The start date must be on or before the end date.");
        }
        return "staff/acquisitions";
    }

    @PostMapping("/staff/acquisitions")
    public String addAcquisition(
            @RequestParam int bookId,
            @RequestParam int vendorId,
            @RequestParam LocalDate orderDate,
            @RequestParam int quantity,
            @RequestParam BigDecimal purchasePrice,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        if (bookId <= 0 || vendorId <= 0 || orderDate == null || orderDate.isAfter(LocalDate.now())
                || quantity <= 0
                || purchasePrice.signum() < 0 || purchasePrice.scale() > 2
                || purchasePrice.precision() > 10) {
            redirectAttributes.addFlashAttribute("err",
                "Select a valid book and vendor, use an order date no later than today, enter a positive quantity, and a non-negative total purchase amount with at most two decimal places.");
            return "redirect:/staff/acquisitions";
        }

        Integer employeeId = session.getAttribute("employeeId") instanceof Number id
            ? id.intValue() : null;
        if (employeeId == null
                || !exists("BOOK", "Book_ID", bookId)
                || !exists("VENDOR", "Vendor_ID", vendorId)
                || !exists("LIBRARY_STAFF", "Employee_ID", employeeId)) {
            redirectAttributes.addFlashAttribute("err",
                "The selected book, vendor, or signed-in staff record could not be found.");
            return "redirect:/staff/acquisitions";
        }

        try {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                var statement = connection.prepareStatement(
                    "INSERT INTO ACQUISITION " +
                    "(Book_ID, Vendor_ID, Employee_ID, Order_Date, Quantity, Purchase_Price) " +
                    "VALUES (?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
                statement.setInt(1, bookId);
                statement.setInt(2, vendorId);
                statement.setInt(3, employeeId);
                statement.setObject(4, orderDate);
                statement.setInt(5, quantity);
                statement.setBigDecimal(6, purchasePrice);
                return statement;
            }, keyHolder);
            Number acquisitionId = keyHolder.getKey();
            if (acquisitionId == null) {
                throw new IllegalStateException("The database did not return an acquisition ID.");
            }
            redirectAttributes.addFlashAttribute("msg",
                "Acquisition " + acquisitionId + " recorded. Purchase price is per copy; total expenditure is quantity multiplied by unit price.");
        } catch (DataAccessException e) {
            LOGGER.error("Acquisition insert failed; check the database schema and referenced records.", e);
            redirectAttributes.addFlashAttribute("err",
                "The acquisition could not be saved. Check the database schema and that the referenced book, vendor, and staff records still exist.");
        } catch (IllegalStateException e) {
            LOGGER.error("Acquisition insert completed without a generated ID.", e);
            redirectAttributes.addFlashAttribute("err",
                "The acquisition may have been saved, but its generated ID was not returned. Verify the record before retrying.");
        }
        return "redirect:/staff/acquisitions";
    }

    @PostMapping("/staff/acquisitions/{acquisitionId}/receive")
    public String receiveAcquisition(
            @PathVariable int acquisitionId,
            @RequestParam int quantityReceived,
            HttpSession session,
            RedirectAttributes redirectAttributes) {
        if (quantityReceived <= 0) {
            redirectAttributes.addFlashAttribute("err", "Enter a positive quantity physically received.");
            return "redirect:/staff/acquisitions";
        }
        Integer employeeId = session.getAttribute("employeeId") instanceof Number id
            ? id.intValue() : null;
        if (acquisitionId <= 0 || employeeId == null || !exists("LIBRARY_STAFF", "Employee_ID", employeeId)) {
            redirectAttributes.addFlashAttribute("err",
                "The acquisition or signed-in staff record could not be validated.");
            return "redirect:/staff/acquisitions";
        }

        try {
            if (!hasReceiptSchema()) {
                redirectAttributes.addFlashAttribute("err",
                    "Copy receiving is unavailable until the database migration sql/05_acquisition_receiving_and_copy_ids.sql has been applied.");
                return "redirect:/staff/acquisitions";
            }
            String result = transactionTemplate.execute(status -> {
                List<Map<String, Object>> acquisition = jdbc.queryForList(
                    "SELECT Acquisition_ID, Book_ID, Quantity FROM ACQUISITION " +
                    "WHERE Acquisition_ID=? FOR UPDATE", acquisitionId);
                if (acquisition.isEmpty()) {
                    return "Acquisition " + acquisitionId + " was not found.";
                }
                Map<String, Object> order = acquisition.get(0);
                int orderedQuantity = ((Number) order.get("Quantity")).intValue();
                Integer receivedSoFar = jdbc.queryForObject(
                    "SELECT COALESCE(SUM(Quantity_Received),0) FROM ACQUISITION_RECEIPT " +
                    "WHERE Acquisition_ID=?", Integer.class, acquisitionId);
                int remaining = orderedQuantity - (receivedSoFar == null ? 0 : receivedSoFar);
                if (quantityReceived > remaining) {
                    return "Cannot receive " + quantityReceived + " copies; only " + remaining
                        + " remain on this acquisition.";
                }

                jdbc.update(
                    "INSERT INTO ACQUISITION_RECEIPT " +
                    "(Acquisition_ID, Employee_ID, Quantity_Received) VALUES (?,?,?)",
                    acquisitionId, employeeId, quantityReceived);

                int bookId = ((Number) order.get("Book_ID")).intValue();
                for (int i = 0; i < quantityReceived; i++) {
                    int copyIndex = i;
                    KeyHolder copyKey = new GeneratedKeyHolder();
                    jdbc.update(connection -> {
                        var statement = connection.prepareStatement(
                            "INSERT INTO COPY (Book_ID, Accession_Number, Shelf_Number, Status, Acquisition_ID) " +
                            "VALUES (?,?,?,'Available',?)",
                            Statement.RETURN_GENERATED_KEYS);
                        statement.setInt(1, bookId);
                        statement.setString(2, "PENDING-" + acquisitionId + "-" + copyIndex);
                        statement.setString(3, "");
                        statement.setInt(4, acquisitionId);
                        return statement;
                    }, copyKey);
                    Number copyId = copyKey.getKey();
                    if (copyId == null) {
                        throw new IllegalStateException("The database did not return a copy ID.");
                    }
                    int changed = jdbc.update(
                        "UPDATE COPY SET Accession_Number=? WHERE Copy_ID=?",
                        "ACC" + copyId, copyId.intValue());
                    if (changed != 1) {
                        throw new IllegalStateException("The generated copy could not be assigned an accession number.");
                    }
                }
                return null;
            });
            if (result == null) {
                redirectAttributes.addFlashAttribute("msg",
                    quantityReceived + " received copy/copies were added to inventory for acquisition "
                        + acquisitionId + ". IDs and accession numbers were generated.");
            } else {
                redirectAttributes.addFlashAttribute("err", result);
            }
        } catch (DataAccessException | IllegalStateException e) {
            LOGGER.error("Acquisition receipt failed; the receipt transaction was rolled back.", e);
            redirectAttributes.addFlashAttribute("err",
                "Receipt was not recorded and no copies were added. Check the database migration and acquisition references, then retry.");
        }
        return "redirect:/staff/acquisitions";
    }

    @GetMapping("/staff/books")
    public String newBookForm(Model model) {
        model.addAttribute("sections", jdbc.queryForList(
            "SELECT Section_ID, Section_Name FROM SECTION ORDER BY Section_Name"));
        model.addAttribute("bookTypes", jdbc.queryForList(
            "SELECT Book_Type_ID, Type_Name FROM BOOK_TYPE ORDER BY Type_Name"));
        return "staff/books";
    }

    @PostMapping("/staff/books")
    public String addBook(
            @RequestParam String title,
            @RequestParam(required = false) String edition,
            @RequestParam(required = false) String publisher,
            @RequestParam BigDecimal price,
            @RequestParam int sectionId,
            @RequestParam int bookTypeId,
            @RequestParam(required = false) String authors,
            RedirectAttributes redirectAttributes) {
        List<String[]> authorNames;
        try {
            authorNames = parseAuthors(authors);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("err", e.getMessage());
            return "redirect:/staff/books";
        }
        if (authorNames.isEmpty()) {
            redirectAttributes.addFlashAttribute("err", "Enter at least one author for the book.");
            return "redirect:/staff/books";
        }
        if (title == null || title.isBlank() || title.trim().length() > 200
                || price.signum() < 0 || price.scale() > 2 || price.precision() > 10
                || sectionId <= 0 || bookTypeId <= 0) {
            redirectAttributes.addFlashAttribute("err",
                "Enter a title, non-negative price with at most two decimal places, and valid section and book type.");
            return "redirect:/staff/books";
        }
        if (tooLong(edition, 50) || tooLong(publisher, 150)
                || !exists("SECTION", "Section_ID", sectionId)
                || !exists("BOOK_TYPE", "Book_Type_ID", bookTypeId)) {
            redirectAttributes.addFlashAttribute("err",
                "The book details exceed database limits or the selected section/book type does not exist.");
            return "redirect:/staff/books";
        }

        try {
            record BookInsertResult(int bookId, boolean duplicate) {
            }
            BookInsertResult result = transactionTemplate.execute(status -> {
                jdbc.queryForObject(
                    "SELECT Section_ID FROM SECTION WHERE Section_ID=? FOR UPDATE",
                    Integer.class, sectionId);
                Integer duplicateId = findIdenticalBook(
                    title.trim(), emptyToNull(edition), emptyToNull(publisher), price,
                    sectionId, bookTypeId, authorNames);
                if (duplicateId != null) {
                    return new BookInsertResult(duplicateId, true);
                }

                KeyHolder bookKey = new GeneratedKeyHolder();
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement(
                        "INSERT INTO BOOK (Title, Edition, Publisher, Price, Section_ID, Book_Type_ID) " +
                        "VALUES (?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS);
                    statement.setString(1, title.trim());
                    statement.setString(2, emptyToNull(edition));
                    statement.setString(3, emptyToNull(publisher));
                    statement.setBigDecimal(4, price);
                    statement.setInt(5, sectionId);
                    statement.setInt(6, bookTypeId);
                    return statement;
                }, bookKey);
                Number generatedBookId = bookKey.getKey();
                if (generatedBookId == null) {
                    throw new IllegalStateException("The database did not return a book ID.");
                }
                for (String[] author : authorNames) {
                    KeyHolder authorKey = new GeneratedKeyHolder();
                    jdbc.update(connection -> {
                        var statement = connection.prepareStatement(
                            "INSERT INTO AUTHOR (First_Name, Middle_Name, Last_Name) VALUES (?,?,?)",
                            Statement.RETURN_GENERATED_KEYS);
                        statement.setString(1, author[0]);
                        statement.setString(2, emptyToNull(author[1]));
                        statement.setString(3, author[2]);
                        return statement;
                    }, authorKey);
                    Number generatedAuthorId = authorKey.getKey();
                    if (generatedAuthorId == null) {
                        throw new IllegalStateException("The database did not return an author ID.");
                    }
                    jdbc.update(
                        "INSERT INTO BOOK_AUTHOR (Book_ID, Author_ID) VALUES (?,?)",
                        generatedBookId.intValue(), generatedAuthorId.intValue());
                }
                return new BookInsertResult(generatedBookId.intValue(), false);
            });
            if (result.duplicate()) {
                redirectAttributes.addFlashAttribute("msg",
                    "An identical catalog record already exists as Book ID " + result.bookId()
                        + ". No duplicate was created.");
            } else {
                redirectAttributes.addFlashAttribute("msg",
                    "Book " + result.bookId() + " added. No physical copy was created.");
            }
        } catch (DataAccessException | IllegalStateException e) {
            LOGGER.error("Book and author insert failed; the transaction was rolled back.", e);
            redirectAttributes.addFlashAttribute("err",
                "The book could not be saved. Verify that the database schema supports generated IDs and the selected references remain valid.");
        }
        return "redirect:/staff/books";
    }

    private Integer findIdenticalBook(
            String title,
            String edition,
            String publisher,
            BigDecimal price,
            int sectionId,
            int bookTypeId,
            List<String[]> authorNames) {
        List<Integer> candidates = jdbc.queryForList(
            "SELECT Book_ID FROM BOOK " +
            "WHERE LOWER(TRIM(Title))=LOWER(?) " +
            "AND COALESCE(LOWER(TRIM(Edition)),'')=COALESCE(LOWER(?),'') " +
            "AND COALESCE(LOWER(TRIM(Publisher)),'')=COALESCE(LOWER(?),'') " +
            "AND Price=? AND Section_ID=? AND Book_Type_ID=? ORDER BY Book_ID",
            Integer.class, title, edition, publisher, price, sectionId, bookTypeId);
        List<String> expectedAuthors = authorNames.stream()
            .map(author -> authorKey(author[0], author[1], author[2]))
            .sorted()
            .toList();
        for (Integer candidateId : candidates) {
            List<Map<String, Object>> existingAuthors = jdbc.queryForList(
                "SELECT A.First_Name, A.Middle_Name, A.Last_Name " +
                "FROM BOOK_AUTHOR BA JOIN AUTHOR A ON A.Author_ID=BA.Author_ID " +
                "WHERE BA.Book_ID=?",
                candidateId);
            List<String> actualAuthors = existingAuthors.stream()
                .map(author -> authorKey(
                    (String) author.get("First_Name"),
                    (String) author.get("Middle_Name"),
                    (String) author.get("Last_Name")))
                .sorted()
                .toList();
            if (expectedAuthors.equals(actualAuthors)) {
                return candidateId;
            }
        }
        return null;
    }

    private static String authorKey(String first, String middle, String last) {
        return normalizeName(first) + "\u0000" + normalizeName(middle) + "\u0000" + normalizeName(last);
    }

    private static String normalizeName(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    @GetMapping("/staff/vendors")
    public String vendors(@RequestParam(required = false) String q, Model model) {
        String search = q == null ? "" : q.trim();
        model.addAttribute("vendors", jdbc.queryForList(
            "SELECT V.Vendor_ID, V.First_Name, V.Middle_Name, V.Last_Name, V.Street, V.City, V.State, V.PIN_Code, " +
            "       (SELECT GROUP_CONCAT(DISTINCT VP.Phone_Number ORDER BY VP.Phone_Number SEPARATOR ', ') " +
            "        FROM VENDOR_PHONE VP WHERE VP.Vendor_ID=V.Vendor_ID) AS Phone_Numbers, " +
            "       (SELECT GROUP_CONCAT(DISTINCT VE.Email ORDER BY VE.Email SEPARATOR ', ') " +
            "        FROM VENDOR_EMAIL VE WHERE VE.Vendor_ID=V.Vendor_ID) AS Emails " +
            "FROM VENDOR V " +
            "WHERE ?='' OR CONCAT_WS(' ', V.Vendor_ID, V.First_Name, V.Middle_Name, V.Last_Name, " +
            "V.City, V.State) LIKE ? " +
            "ORDER BY V.Last_Name, V.First_Name LIMIT 200",
            search, "%" + search + "%"));
        model.addAttribute("q", search);
        return "staff/vendors";
    }

    @GetMapping("/staff/vendors/{vendorId}")
    public String vendorDetails(@PathVariable int vendorId, Model model, RedirectAttributes redirectAttributes) {
        List<Map<String, Object>> vendor = jdbc.queryForList(
            "SELECT Vendor_ID, First_Name, Middle_Name, Last_Name, Street, City, State, PIN_Code " +
            "FROM VENDOR WHERE Vendor_ID=?", vendorId);
        if (vendor.isEmpty()) {
            redirectAttributes.addFlashAttribute("err", "Vendor " + vendorId + " was not found.");
            return "redirect:/staff/vendors";
        }
        model.addAttribute("vendor", vendor.get(0));
        model.addAttribute("phones", jdbc.queryForList(
            "SELECT Phone_Number FROM VENDOR_PHONE WHERE Vendor_ID=? ORDER BY Phone_Number", vendorId));
        model.addAttribute("emails", jdbc.queryForList(
            "SELECT Email FROM VENDOR_EMAIL WHERE Vendor_ID=? ORDER BY Email", vendorId));
        model.addAttribute("history", jdbc.queryForList(
            "SELECT AC.Acquisition_ID, AC.Order_Date, AC.Quantity, AC.Purchase_Price AS Unit_Purchase_Price, " +
            "       AC.Purchase_Price * AC.Quantity AS Total_Purchase_Price, B.Title, " +
            "       S.Employee_ID, CONCAT(S.First_Name,' ',S.Last_Name) AS Staff_Name " +
            "FROM ACQUISITION AC JOIN BOOK B ON B.Book_ID=AC.Book_ID " +
            "JOIN LIBRARY_STAFF S ON S.Employee_ID=AC.Employee_ID " +
            "WHERE AC.Vendor_ID=? ORDER BY AC.Order_Date DESC, AC.Acquisition_ID DESC LIMIT 200",
            vendorId));
        boolean receiptSchemaAvailable = hasReceiptSchema();
        String receivedTotalExpression = receiptSchemaAvailable
            ? "COALESCE(SUM(COALESCE(R.Quantity_Received,0)),0)"
            : "0";
        String receiptJoin = receiptSchemaAvailable
            ? " LEFT JOIN (SELECT Acquisition_ID, SUM(Quantity_Received) AS Quantity_Received " +
                "FROM ACQUISITION_RECEIPT GROUP BY Acquisition_ID) R ON R.Acquisition_ID=AC.Acquisition_ID"
            : "";
        model.addAttribute("expenditureByPeriod", jdbc.queryForList(
            "SELECT COALESCE(SUM(AC.Purchase_Price * AC.Quantity),0) AS Recorded_Expenditure, " +
            "       COUNT(*) AS Acquisition_Count, COALESCE(SUM(AC.Quantity),0) AS Quantity_Ordered, " +
            "       " + receivedTotalExpression + " AS Quantity_Received, " +
            "       COALESCE(SUM(AC.Quantity),0)-" + receivedTotalExpression + " AS Quantity_Outstanding " +
            "FROM ACQUISITION AC" + receiptJoin + " WHERE AC.Vendor_ID=?", vendorId));
        model.addAttribute("vendorId", vendorId);
        model.addAttribute("receiptSchemaAvailable", receiptSchemaAvailable);
        return "staff/vendor-detail";
    }

    @PostMapping("/staff/vendors")
    public String addVendor(
            @RequestParam String firstName,
            @RequestParam(required = false) String middleName,
            @RequestParam String lastName,
            @RequestParam(required = false) String street,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String pinCode,
            @RequestParam(required = false) String phoneNumbers,
            @RequestParam(required = false) String emails,
            RedirectAttributes redirectAttributes) {
        String validationError = validateVendor(firstName, middleName, lastName,
            street, city, state, pinCode, phoneNumbers, emails);
        if (validationError != null) {
            redirectAttributes.addFlashAttribute("err", validationError);
            return "redirect:/staff/vendors";
        }
        try {
            record VendorInsertResult(int vendorId, boolean duplicate) {
            }
            VendorInsertResult result = transactionTemplate.execute(status -> {
                Integer lockAcquired = jdbc.queryForObject(
                    "SELECT GET_LOCK('library.vendor-create', 10)", Integer.class);
                if (lockAcquired == null || lockAcquired != 1) {
                    throw new IllegalStateException("Could not safely check for a duplicate vendor. Please retry.");
                }
                try {
                    Integer duplicateId = findIdenticalVendor(
                        firstName, middleName, lastName, street, city, state, pinCode,
                        phoneNumbers, emails);
                    if (duplicateId != null) {
                        return new VendorInsertResult(duplicateId, true);
                    }

                KeyHolder keyHolder = new GeneratedKeyHolder();
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement(
                    "INSERT INTO VENDOR " +
                    "(First_Name, Middle_Name, Last_Name, Street, City, State, PIN_Code) " +
                    "VALUES (?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
                    statement.setString(1, firstName.trim());
                    statement.setString(2, emptyToNull(middleName));
                    statement.setString(3, lastName.trim());
                    statement.setString(4, emptyToNull(street));
                    statement.setString(5, emptyToNull(city));
                    statement.setString(6, emptyToNull(state));
                    statement.setString(7, emptyToNull(pinCode));
                    return statement;
                }, keyHolder);
                Number generatedId = keyHolder.getKey();
                if (generatedId == null) {
                    throw new IllegalStateException("The database did not return a vendor ID.");
                }
                addContacts(generatedId.intValue(), phoneNumbers, emails);
                    return new VendorInsertResult(generatedId.intValue(), false);
                } finally {
                    Integer lockReleased = jdbc.queryForObject(
                        "SELECT RELEASE_LOCK('library.vendor-create')", Integer.class);
                    if (lockReleased == null || lockReleased != 1) {
                        throw new IllegalStateException("Could not release the vendor duplicate-check lock.");
                    }
                }
            });
            if (result.duplicate()) {
                redirectAttributes.addFlashAttribute("msg",
                    "An identical vendor record already exists as Vendor ID " + result.vendorId()
                        + ". No duplicate was created.");
                return "redirect:/staff/vendors";
            }
            redirectAttributes.addFlashAttribute("msg", "Vendor " + result.vendorId() + " added.");
            return "redirect:/staff/vendors/" + result.vendorId();
        } catch (DataAccessException | IllegalStateException e) {
            LOGGER.error("Vendor and contact insert failed; the transaction was rolled back.", e);
            redirectAttributes.addFlashAttribute("err",
                "Vendor could not be added. Check that all values fit the database fields and that the database schema is current.");
        }
        return "redirect:/staff/vendors";
    }

    private Integer findIdenticalVendor(
            String firstName,
            String middleName,
            String lastName,
            String street,
            String city,
            String state,
            String pinCode,
            String phoneNumbers,
            String emails) {
        List<Map<String, Object>> candidates = jdbc.queryForList(
            "SELECT Vendor_ID FROM VENDOR " +
            "WHERE LOWER(TRIM(First_Name))=? " +
            "AND COALESCE(LOWER(TRIM(Middle_Name)),'')=? " +
            "AND LOWER(TRIM(Last_Name))=? " +
            "AND COALESCE(LOWER(TRIM(Street)),'')=? " +
            "AND COALESCE(LOWER(TRIM(City)),'')=? " +
            "AND COALESCE(LOWER(TRIM(State)),'')=? " +
            "AND COALESCE(LOWER(TRIM(PIN_Code)),'')=? " +
            "ORDER BY Vendor_ID FOR UPDATE",
            normalizeName(firstName), normalizeName(middleName), normalizeName(lastName),
            normalizeName(street), normalizeName(city), normalizeName(state), normalizeName(pinCode));
        List<String> expectedPhones = normalizedContacts(phoneNumbers, false);
        List<String> expectedEmails = normalizedContacts(emails, true);
        for (Map<String, Object> candidate : candidates) {
            int vendorId = ((Number) candidate.get("Vendor_ID")).intValue();
            List<String> actualPhones = jdbc.queryForList(
                "SELECT Phone_Number FROM VENDOR_PHONE WHERE Vendor_ID=? ORDER BY Phone_Number",
                String.class, vendorId).stream()
                .map(phone -> normalizeName(phone))
                .sorted()
                .toList();
            List<String> actualEmails = jdbc.queryForList(
                "SELECT Email FROM VENDOR_EMAIL WHERE Vendor_ID=? ORDER BY Email",
                String.class, vendorId).stream()
                .map(email -> normalizeName(email))
                .sorted()
                .toList();
            if (expectedPhones.equals(actualPhones) && expectedEmails.equals(actualEmails)) {
                return vendorId;
            }
        }
        return null;
    }

    private static List<String> normalizedContacts(String values, boolean lowercase) {
        return splitContacts(values).stream()
            .map(value -> lowercase ? normalizeName(value) : value)
            .sorted()
            .toList();
    }

    @PostMapping("/staff/vendors/{vendorId}")
    public String updateVendor(
            @PathVariable int vendorId,
            @RequestParam String firstName,
            @RequestParam(required = false) String middleName,
            @RequestParam String lastName,
            @RequestParam(required = false) String street,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String pinCode,
            @RequestParam(required = false) String phoneNumbers,
            @RequestParam(required = false) String emails,
            RedirectAttributes redirectAttributes) {
        String validationError = validateVendor(firstName, middleName, lastName,
            street, city, state, pinCode, phoneNumbers, emails);
        if (validationError != null) {
            redirectAttributes.addFlashAttribute("err", validationError);
            return "redirect:/staff/vendors/" + vendorId;
        }

        try {
            Boolean updated = transactionTemplate.execute(status -> {
                int changed = jdbc.update(
                    "UPDATE VENDOR SET First_Name=?, Middle_Name=?, Last_Name=?, Street=?, City=?, State=?, PIN_Code=? " +
                    "WHERE Vendor_ID=?",
                    firstName.trim(), emptyToNull(middleName), lastName.trim(), emptyToNull(street),
                    emptyToNull(city), emptyToNull(state), emptyToNull(pinCode), vendorId);
                if (changed == 0 && !exists("VENDOR", "Vendor_ID", vendorId)) {
                    return false;
                }
                addContacts(vendorId, phoneNumbers, emails);
                return true;
            });
            if (!Boolean.TRUE.equals(updated)) {
                redirectAttributes.addFlashAttribute("err", "Vendor " + vendorId + " was not found.");
                return "redirect:/staff/vendors";
            }
            redirectAttributes.addFlashAttribute("msg", "Vendor " + vendorId + " updated.");
        } catch (DataAccessException e) {
            redirectAttributes.addFlashAttribute("err",
                "Vendor could not be updated. Check the supplied values and try again.");
        }
        return "redirect:/staff/vendors/" + vendorId;
    }

    private List<Map<String, Object>> expenditureByVendor(LocalDate fromDate, LocalDate toDate, Integer vendorId) {
        StringBuilder acquisitionJoin = new StringBuilder(" LEFT JOIN ACQUISITION AC ON AC.Vendor_ID=V.Vendor_ID");
        List<Object> parameters = new ArrayList<>();
        if (fromDate != null) {
            acquisitionJoin.append(" AND AC.Order_Date>=?");
            parameters.add(fromDate);
        }
        if (toDate != null) {
            acquisitionJoin.append(" AND AC.Order_Date<=?");
            parameters.add(toDate);
        }

        StringBuilder where = new StringBuilder();
        if (vendorId != null) {
            where.append(" WHERE V.Vendor_ID=?");
            parameters.add(vendorId);
        }
        return jdbc.queryForList(
            "SELECT V.Vendor_ID, CONCAT(V.First_Name,' ',V.Last_Name) AS Vendor_Name, " +
            "       COUNT(AC.Acquisition_ID) AS Acquisition_Count, COALESCE(SUM(AC.Quantity),0) AS Quantity_Ordered, " +
            "       COALESCE(SUM(AC.Purchase_Price * AC.Quantity),0) AS Recorded_Expenditure " +
            "FROM VENDOR V" + acquisitionJoin + where +
            " GROUP BY V.Vendor_ID, V.First_Name, V.Last_Name ORDER BY Recorded_Expenditure DESC",
            parameters.toArray());
    }

    private static void appendDateFilters(
            StringBuilder where, List<Object> parameters, String column, LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null) {
                where.append(" AND ").append(column).append(">=?");
            parameters.add(fromDate);
        }
        if (toDate != null) {
            where.append(" AND ").append(column).append("<=?");
            parameters.add(toDate);
        }
    }

    private boolean exists(String table, String idColumn, int id) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM " + table + " WHERE " + idColumn + "=?", Integer.class, id);
        return count != null && count > 0;
    }

    private boolean hasReceiptSchema() {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables T " +
            "JOIN information_schema.columns C ON C.table_schema=T.table_schema " +
            "AND C.table_name='COPY' AND C.column_name='Acquisition_ID' " +
            "WHERE T.table_schema=DATABASE() AND T.table_name=?",
            Integer.class, "ACQUISITION_RECEIPT");
        return count != null && count > 0;
    }

    private String validateVendor(
            String firstName, String middleName, String lastName,
            String street, String city, String state, String pinCode, String phoneNumbers, String emails) {
        if (firstName == null || firstName.isBlank()
                || lastName == null || lastName.isBlank()) {
            return "First name and last name are required.";
        }
        if (tooLong(firstName, 50) || tooLong(middleName, 50) || tooLong(lastName, 50)
                || tooLong(street, 100) || tooLong(city, 50) || tooLong(state, 50) || tooLong(pinCode, 10)) {
            return "One or more vendor fields exceed the maximum length allowed by the database.";
        }
        for (String phone : splitContacts(phoneNumbers)) {
            if (!PHONE_PATTERN.matcher(phone).matches()) {
                return "Enter phone numbers containing only digits and common phone punctuation.";
            }
        }
        for (String email : splitContacts(emails)) {
            if (!EMAIL_PATTERN.matcher(email).matches() || email.length() > 150) {
                return "Enter valid email addresses no longer than 150 characters.";
            }
        }
        return null;
    }

    private void addContacts(int vendorId, String phoneNumbers, String emails) {
        for (String phone : splitContacts(phoneNumbers)) {
            jdbc.update(
                "INSERT IGNORE INTO VENDOR_PHONE (Vendor_ID, Phone_Number) VALUES (?,?)",
                vendorId, phone);
        }
        for (String email : splitContacts(emails)) {
            jdbc.update(
                "INSERT IGNORE INTO VENDOR_EMAIL (Vendor_ID, Email) VALUES (?,?)",
                vendorId, email);
        }
    }

    private static List<String> splitContacts(String values) {
        if (values == null || values.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(values.split(","))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .distinct()
            .toList();
    }

    private static boolean tooLong(String value, int maxLength) {
        return value != null && value.length() > maxLength;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static List<String[]> parseAuthors(String authors) {
        List<String[]> parsed = new ArrayList<>();
        if (authors == null || authors.isBlank()) {
            return parsed;
        }
        for (String line : authors.split("\\R")) {
            String[] parts = line.split("\\|", -1);
            if (parts.length != 2 && parts.length != 3) {
                throw new IllegalArgumentException("Enter each author on a separate line as First|Last or First|Middle|Last.");
            }
            String first = parts[0].trim();
            String middle = parts.length == 3 ? parts[1].trim() : "";
            String last = parts[parts.length - 1].trim();
            if (first.isEmpty() || last.isEmpty() || tooLong(first, 50)
                    || tooLong(middle, 50) || tooLong(last, 50)) {
                throw new IllegalArgumentException("Each author needs a first and last name of at most 50 characters.");
            }
            parsed.add(new String[] {first, middle, last});
        }
        return parsed;
    }

}
