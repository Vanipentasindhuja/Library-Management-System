package edu.iitbhu.library;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FinePaymentService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final LibraryNotificationService notifications;

    public FinePaymentService(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            LibraryNotificationService notifications) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.notifications = notifications;
    }

    public boolean isPaymentSchemaAvailable() {
        Integer tableCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " +
            "WHERE table_schema=DATABASE() AND table_name='SIMULATED_FINE_PAYMENT'",
            Integer.class);
        return tableCount != null && tableCount > 0;
    }

    public SimulatedPayment recordSimulatedPayment(int fineId, int memberId) {
        requirePaymentTable();
        SimulatedPayment payment = transactions.execute(status -> {
            Map<String, Object> fine = findFineForUpdate(fineId, memberId);
            if (!"Unpaid".equals(fine.get("Payment_Status"))) {
                List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT Payment_ID, Receipt_Number, Amount, Paid_At FROM SIMULATED_FINE_PAYMENT " +
                    "WHERE Fine_ID=? AND Member_ID=?", fineId, memberId);
                if (!existing.isEmpty()) {
                    return toPayment(existing.get(0));
                }
                throw new FinePaymentException("This fine has already been paid.");
            }

            BigDecimal amount = (BigDecimal) fine.get("Fine_Amount");
            if (amount.signum() <= 0) {
                throw new FinePaymentException("Only a positive unpaid fine can be simulated as paid.");
            }
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                var statement = connection.prepareStatement(
                    "INSERT INTO SIMULATED_FINE_PAYMENT (Fine_ID, Member_ID, Amount) VALUES (?,?,?)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
                statement.setInt(1, fineId);
                statement.setInt(2, memberId);
                statement.setBigDecimal(3, amount);
                return statement;
            }, keyHolder);
            Number paymentId = keyHolder.getKey();
            if (paymentId == null) {
                throw new FinePaymentException("The database did not assign a payment record ID.");
            }
            String receiptNumber = "SIM-" + paymentId.longValue();
            int receiptUpdated = jdbc.update(
                "UPDATE SIMULATED_FINE_PAYMENT SET Receipt_Number=? WHERE Payment_ID=?",
                receiptNumber, paymentId.longValue());
            int fineUpdated = jdbc.update(
                "UPDATE FINE SET Payment_Status='Paid', Payment_Date=CURDATE() " +
                "WHERE Fine_ID=? AND Payment_Status='Unpaid'",
                fineId);
            if (receiptUpdated != 1 || fineUpdated != 1) {
                throw new FinePaymentException(
                    "The simulated payment could not be recorded; the transaction was rolled back.");
            }
            notifications.queueMemberNotification(
                memberId,
                "PAYMENT_RECEIPT:" + paymentId.longValue(),
                "PAYMENT_RECEIPT",
                "Library simulated-payment receipt " + receiptNumber,
                "Demo-only payment recorded. Receipt: " + receiptNumber
                    + ". Amount: INR " + amount + ". No real banking transaction was made.");
            return toPayment(jdbc.queryForMap(
                "SELECT Payment_ID, Receipt_Number, Amount, Paid_At " +
                "FROM SIMULATED_FINE_PAYMENT WHERE Payment_ID=?",
                paymentId.longValue()));
        });
        if (payment == null) {
            throw new FinePaymentException("The simulated payment did not return a receipt.");
        }
        return payment;
    }

    public List<Map<String, Object>> paymentHistory(int memberId) {
        if (!isPaymentSchemaAvailable()) {
            return List.of();
        }
        return jdbc.queryForList(
            "SELECT P.Payment_ID, P.Receipt_Number, P.Fine_ID, P.Amount, P.Paid_At, B.Title " +
            "FROM SIMULATED_FINE_PAYMENT P " +
            "JOIN ISSUE_RECORD IR ON IR.Issue_ID=(SELECT F.Issue_ID FROM FINE F WHERE F.Fine_ID=P.Fine_ID) " +
            "JOIN COPY C ON C.Copy_ID=IR.Copy_ID JOIN BOOK B ON B.Book_ID=C.Book_ID " +
            "WHERE P.Member_ID=? ORDER BY P.Paid_At DESC, P.Payment_ID DESC",
            memberId);
    }

    public SimulatedPayment receipt(long paymentId, int memberId) {
        requirePaymentTable();
        try {
            return toPayment(jdbc.queryForMap(
                "SELECT Payment_ID, Receipt_Number, Amount, Paid_At " +
                "FROM SIMULATED_FINE_PAYMENT WHERE Payment_ID=? AND Member_ID=?",
                paymentId, memberId));
        } catch (EmptyResultDataAccessException e) {
            throw new FinePaymentException("Payment receipt was not found for this account.", e);
        }
    }

    private Map<String, Object> findFineForUpdate(int fineId, int memberId) {
        try {
            return jdbc.queryForMap(
                "SELECT F.Fine_Amount, F.Payment_Status FROM FINE F " +
                "JOIN ISSUE_RECORD IR ON IR.Issue_ID=F.Issue_ID " +
                "WHERE F.Fine_ID=? AND IR.Member_ID=? FOR UPDATE",
                fineId, memberId);
        } catch (EmptyResultDataAccessException e) {
            throw new FinePaymentException("That fine does not belong to your account.", e);
        }
    }

    private SimulatedPayment toPayment(Map<String, Object> row) {
        Object paidAt = row.get("Paid_At");
        return new SimulatedPayment(
            ((Number) row.get("Payment_ID")).longValue(),
            (String) row.get("Receipt_Number"),
            (BigDecimal) row.get("Amount"),
            paidAt == null ? null : paidAt.toString());
    }

    private void requirePaymentTable() {
        if (!isPaymentSchemaAvailable()) {
            throw new FinePaymentException(
                "Simulated payment history is not enabled. Apply sql/07_workflow_features.sql first.");
        }
    }

    public record SimulatedPayment(long paymentId, String receiptNumber, BigDecimal amount, String paidAt) {}
}
