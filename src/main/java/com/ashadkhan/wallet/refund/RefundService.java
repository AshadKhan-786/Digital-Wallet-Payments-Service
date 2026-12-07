package com.ashadkhan.wallet.refund;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

import com.ashadkhan.wallet.audit.AuditLogService;
import com.ashadkhan.wallet.audit.AuditOutcome;
import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.common.RetryingTransactionExecutor;
import com.ashadkhan.wallet.ledger.LedgerService;
import com.ashadkhan.wallet.ledger.LedgerTransaction;
import com.ashadkhan.wallet.ledger.Posting;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.outbox.OutboxWriter;
import com.ashadkhan.wallet.payment.Payment;
import com.ashadkhan.wallet.payment.PaymentRepository;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refunds with a human in the loop:
 * <ol>
 *   <li>{@link #request}: the payments-ops agent or an operator asks for a refund. It is checked
 *       (payment SUCCEEDED, amount still refundable, no other refund pending) and stored
 *       PENDING_APPROVAL. No money moves.</li>
 *   <li>{@link #approve}: a different operator approves. One transaction posts the REFUND to the
 *       ledger (debit the wallet the payment credited, credit the account it came from), adds the
 *       amount to the payment's refunded total, writes the REFUND_COMPLETED outbox event and the audit
 *       line. Or {@link #reject}.</li>
 * </ol>
 * Every request and decision, refused ones included, is written to the audit log.
 *
 * <p>The ledger posting is the refund inside the wallet system; returning money to the card or UPI
 * network is done by the (simulated) gateways and is out of scope here, as for payments.
 */
@Service
public class RefundService {

    static final int MAX_LIST = 200;

    private final RefundRepository refunds;
    private final PaymentRepository payments;
    private final LedgerService ledger;
    private final RetryingTransactionExecutor retryingTx;
    private final OutboxWriter outbox;
    private final AuditLogService audit;
    private final Clock clock;

    public RefundService(RefundRepository refunds, PaymentRepository payments, LedgerService ledger,
                         RetryingTransactionExecutor retryingTx, OutboxWriter outbox, AuditLogService audit,
                         Clock clock) {
        this.refunds = refunds;
        this.payments = payments;
        this.ledger = ledger;
        this.retryingTx = retryingTx;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    /** Not @Transactional: RetryingTransactionExecutor runs each attempt in its own transaction. */
    public RefundView request(long paymentId, BigDecimal amount, String reason, String requestedBy) {
        return audited(requestedBy, "REFUND_REQUEST_REFUSED", "payment:" + paymentId, () -> {
            BigDecimal refundAmount = requireMoney(amount);
            String why = requireText(reason, "reason", 500);
            return retryingTx.execute(() -> {
                Payment payment = payments.findById(paymentId).orElseThrow(() -> new ApiException(
                        ErrorCode.PAYMENT_NOT_FOUND, "Payment " + paymentId + " not found"));
                payment.requireRefundable(refundAmount);
                // Keeps the approval queue clean (e.g. an agent asking twice). It is not what prevents
                // over-refunding: approve() re-checks the payment's refunded total under its version.
                if (refunds.existsByPaymentIdAndStatus(paymentId, RefundStatus.PENDING_APPROVAL)) {
                    throw new ApiException(ErrorCode.REFUND_ALREADY_PENDING,
                            "Payment " + paymentId + " already has a refund waiting for approval");
                }
                Refund refund = refunds.save(Refund.requested(payment, refundAmount, why, requestedBy, clock.instant()));
                audit.record(requestedBy, "REFUND_REQUESTED", "refund:" + refund.getId(),
                        "payment %d, %s %s: %s".formatted(paymentId, refund.getCurrency(),
                                refundAmount.toPlainString(), why), AuditOutcome.OK);
                return RefundView.from(refund);
            });
        });
    }

    public RefundView approve(long refundId, String operator, String note) {
        return audited(operator, "REFUND_APPROVAL_REFUSED", "refund:" + refundId, () -> approveOnce(refundId,
                operator, note == null || note.isBlank() ? null : requireText(note, "note", 500)));
    }

    private RefundView approveOnce(long refundId, String operator, String note) {
        return retryingTx.execute(lockMode -> {
            Refund refund = find(refundId);
            refund.requireApprovableBy(operator);
            Payment payment = payments.findById(refund.getPaymentId()).orElseThrow();
            Instant now = clock.instant();
            // Version-checked: a concurrent approval of another refund of this payment loses and retries.
            payment.recordRefund(refund.getAmount(), now);
            LedgerTransaction posted = ledger.post(new Posting(TransactionType.REFUND, "RFD:" + refund.getId(),
                    refund.getWalletId(), payment.getSourceAccountId(), refund.getAmount(), refund.getCurrency(),
                    "Refund of payment " + payment.getId()), lockMode);
            refund.complete(operator, note, posted.getId(), now);
            outbox.append("refund", refund.getId(), RefundCompletedEvent.TYPE, RefundCompletedEvent.from(refund));
            audit.record(operator, "REFUND_APPROVED", "refund:" + refundId,
                    "posted ledger transaction %d: %s %s back from wallet %d%s".formatted(posted.getId(),
                            refund.getCurrency(), refund.getAmount().toPlainString(), refund.getWalletId(),
                            note == null ? "" : "; note: " + note), AuditOutcome.OK);
            return RefundView.from(refund);
        });
    }

    public RefundView reject(long refundId, String operator, String note) {
        return audited(operator, "REFUND_REJECTION_REFUSED", "refund:" + refundId, () -> {
            String why = requireText(note, "note", 500);
            return retryingTx.execute(() -> {
                Refund refund = find(refundId);
                refund.reject(operator, why, clock.instant());
                audit.record(operator, "REFUND_REJECTED", "refund:" + refundId, why, AuditOutcome.OK);
                return RefundView.from(refund);
            });
        });
    }

    @Transactional(readOnly = true)
    public RefundView get(long refundId) {
        return RefundView.from(find(refundId));
    }

    @Transactional(readOnly = true)
    public List<RefundView> forPayment(long paymentId) {
        return refunds.findByPaymentIdOrderByIdAsc(paymentId).stream().map(RefundView::from).toList();
    }

    /** With a status: that queue, oldest first (PENDING_APPROVAL is the approvers' inbox). Without: newest first. */
    @Transactional(readOnly = true)
    public List<RefundView> list(RefundStatus status, int limit) {
        Limit max = Limit.of(Math.max(1, Math.min(limit, MAX_LIST)));
        List<Refund> found = status == null ? refunds.findAllByOrderByIdDesc(max)
                : refunds.findByStatusOrderByCreatedAtAscIdAsc(status, max);
        return found.stream().map(RefundView::from).toList();
    }

    private Refund find(long refundId) {
        return refunds.findById(refundId)
                .orElseThrow(() -> new ApiException(ErrorCode.REFUND_NOT_FOUND, "Refund " + refundId + " not found"));
    }

    /** Runs the action; if it is refused, records the refusal (in its own transaction) and rethrows. */
    private <T> T audited(String actor, String refusedAction, String target, Supplier<T> action) {
        try {
            return action.get();
        } catch (ApiException e) {
            audit.record(actor, refusedAction, target, e.code() + ": " + e.getMessage(), AuditOutcome.ERROR);
            throw e;
        }
    }

    /** A positive amount with at most two decimals, scaled to two: "250" becomes 250.00. */
    static BigDecimal requireMoney(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "amount must be positive with at most 2 decimal places, e.g. 250.00");
        }
        return amount.setScale(2);
    }

    private static String requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        String text = value.strip();
        if (text.length() > maxLength) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, field + " must be at most " + maxLength + " characters");
        }
        return text;
    }
}
