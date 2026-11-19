package com.ashadkhan.wallet.payment;

import java.math.BigDecimal;
import java.time.Instant;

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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
