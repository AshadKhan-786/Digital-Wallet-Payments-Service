package com.ashadkhan.wallet.refund;

import java.math.BigDecimal;
import java.time.Instant;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.payment.Payment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A request to give back all or part of a SUCCEEDED payment. Created PENDING_APPROVAL by the
 * payments-ops agent or an operator; only a different person can approve it, and only approval moves
 * money: debit the wallet the payment credited, credit the account it came from.
 */
@Entity
@Table(name = "refunds")
public class Refund {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private Long paymentId;

    /** The payer, who receives the refund receipt. */
    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    /** The wallet the payment credited, which the refund debits. */
    @Column(name = "wallet_id", nullable = false, updatable = false)
    private Long walletId;

    @Column(nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RefundStatus status;

    @Column(nullable = false, length = 500, updatable = false)
    private String reason;

    @Column(name = "requested_by", nullable = false, length = 100, updatable = false)
    private String requestedBy;

    @Column(name = "decided_by", length = 100)
    private String decidedBy;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "ledger_transaction_id")
    private Long ledgerTransactionId;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    protected Refund() {
        // for JPA
    }

    static Refund requested(Payment payment, BigDecimal amount, String reason, String requestedBy, Instant now) {
        Refund refund = new Refund();
        refund.paymentId = payment.getId();
        refund.customerId = payment.getCustomerId();
        refund.walletId = payment.getDestinationWalletId();
        refund.amount = amount;
        refund.currency = payment.getCurrency();
        refund.status = RefundStatus.PENDING_APPROVAL;
        refund.reason = reason;
        refund.requestedBy = requestedBy;
        refund.createdAt = now;
        return refund;
    }

    void complete(String operator, String note, long ledgerTransactionId, Instant now) {
        decide(RefundStatus.COMPLETED, operator, note, now);
        this.ledgerTransactionId = ledgerTransactionId;
    }

    void reject(String operator, String note, Instant now) {
        decide(RefundStatus.REJECTED, operator, note, now);
    }

    /** Segregation of duties: whoever asked for a refund cannot also approve it. */
    void requireApprovableBy(String operator) {
        requirePending();
        if (requestedBy.equalsIgnoreCase(operator)) {
            throw new ApiException(ErrorCode.SELF_APPROVAL_NOT_ALLOWED,
                    "Refund " + id + " was requested by " + requestedBy + "; another operator must approve it");
        }
    }

    void requirePending() {
        if (status != RefundStatus.PENDING_APPROVAL) {
            throw new ApiException(ErrorCode.REFUND_NOT_PENDING, "Refund " + id + " is already " + status);
        }
    }

    private void decide(RefundStatus outcome, String operator, String note, Instant now) {
        requirePending();
        this.status = outcome;
        this.decidedBy = operator;
        this.decisionNote = note;
        this.decidedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getWalletId() {
        return walletId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public String getDecidedBy() {
        return decidedBy;
    }

    public String getDecisionNote() {
        return decisionNote;
    }

    public Long getLedgerTransactionId() {
        return ledgerTransactionId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
