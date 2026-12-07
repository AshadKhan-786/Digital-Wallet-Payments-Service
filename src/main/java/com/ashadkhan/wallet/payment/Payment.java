package com.ashadkhan.wallet.payment;

import java.math.BigDecimal;
import java.time.Instant;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** "PAY:{payer}:{Idempotency-Key}", unique: also the reference of its ledger transaction. */
    @Column(nullable = false, length = 120, unique = true, updatable = false)
    private String reference;

    /** The payer. */
    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "destination_wallet_id", nullable = false, updatable = false)
    private Long destinationWalletId;

    @Column(name = "source_account_id")
    private Long sourceAccountId;

    @Column(length = 100)
    private String instrument;

    @Column(name = "gateway_reference", length = 100)
    private String gatewayReference;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "ledger_transaction_id")
    private Long ledgerTransactionId;

    /** Sum of the COMPLETED refunds of this payment; never more than {@link #amount}. */
    @Column(name = "refunded_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal refundedAmount;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
        // for JPA
    }

    static Payment pending(String reference, long customerId, PaymentRequest request, Instant now) {
        Payment payment = new Payment();
        payment.reference = reference;
        payment.customerId = customerId;
        payment.method = request.method();
        payment.status = PaymentStatus.PENDING;
        payment.amount = request.amount();
        payment.currency = request.currency();
        payment.destinationWalletId = request.destinationWalletId();
        payment.refundedAmount = BigDecimal.ZERO.setScale(2);
        payment.createdAt = now;
        payment.updatedAt = now;
        return payment;
    }

    void succeed(FundingSource source, long ledgerTransactionId, Instant now) {
        requirePending();
        this.status = PaymentStatus.SUCCEEDED;
        this.sourceAccountId = source.accountId();
        this.instrument = source.instrument();
        this.gatewayReference = source.gatewayReference();
        this.ledgerTransactionId = ledgerTransactionId;
        this.updatedAt = now;
    }

    void fail(String instrument, String gatewayReference, String reason, Instant now) {
        requirePending();
        this.status = PaymentStatus.FAILED;
        this.instrument = instrument;
        this.gatewayReference = gatewayReference;
        this.failureReason = reason == null ? null : reason.substring(0, Math.min(reason.length(), 255));
        this.updatedAt = now;
    }

    /**
     * Records a refund as it is posted to the ledger. The payment's version check serialises refunds of
     * the same payment, so two approvals at the same moment can never refund more than was paid.
     */
    public void recordRefund(BigDecimal refund, Instant now) {
        requireRefundable(refund);
        this.refundedAmount = refundedAmount.add(refund);
        this.updatedAt = now;
    }

    /** Throws unless this payment SUCCEEDED and still has at least {@code refund} left to refund. */
    public void requireRefundable(BigDecimal refund) {
        if (status != PaymentStatus.SUCCEEDED) {
            throw new ApiException(ErrorCode.REFUND_NOT_ALLOWED,
                    "Payment " + id + " is " + status + "; only a SUCCEEDED payment can be refunded");
        }
        if (refund.compareTo(refundableAmount()) > 0) {
            throw new ApiException(ErrorCode.REFUND_EXCEEDS_PAYMENT, "Payment " + id + " has only "
                    + currency + " " + refundableAmount().toPlainString() + " left to refund");
        }
    }

    /** What is left to refund: the amount minus the completed refunds. */
    public BigDecimal refundableAmount() {
        return amount.subtract(refundedAmount);
    }

    private void requirePending() {
        if (status != PaymentStatus.PENDING) {
            throw new IllegalStateException("Payment " + id + " is already " + status);
        }
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Long getDestinationWalletId() {
        return destinationWalletId;
    }

    public Long getSourceAccountId() {
        return sourceAccountId;
    }

    public String getInstrument() {
        return instrument;
    }

    public String getGatewayReference() {
        return gatewayReference;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Long getLedgerTransactionId() {
        return ledgerTransactionId;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
