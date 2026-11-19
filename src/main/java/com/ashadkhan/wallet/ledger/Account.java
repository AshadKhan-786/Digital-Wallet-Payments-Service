package com.ashadkhan.wallet.ledger;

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

/**
 * A ledger account: a customer's wallet or an internal system account.
 *
 * <p>The balance is a cached total of the account's ledger entries, kept in the same transaction
 * as the entries so it can be read in O(1). {@link #debit} and {@link #credit} are package-private:
 * only {@link LedgerService} can change a balance, and only as half of a balanced posting.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Owner of a WALLET; null for SYSTEM accounts. */
    @Column(name = "customer_id")
    private Long customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountType type;

    /** Stable name of a SYSTEM account, e.g. UPI_SETTLEMENT_INR; null for wallets. */
    @Column(length = 40, unique = true)
    private String code;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    /**
     * Optimistic lock. Hibernate writes {@code UPDATE ... SET version = v + 1 WHERE id = ? AND version = v};
     * if another transaction changed the row first, no row matches and the update fails instead of
     * silently overwriting the other transaction's balance (a "lost update").
     */
    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
        // for JPA
    }

    public static Account openWallet(long customerId, String currency, Instant now) {
        Account account = new Account();
        account.customerId = customerId;
        account.type = AccountType.WALLET;
        account.currency = currency;
        account.balance = BigDecimal.ZERO.setScale(2);
        account.status = AccountStatus.ACTIVE;
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }

    /** System accounts are created by Flyway migrations; this factory exists for tests. */
    static Account systemAccount(String code, String currency, Instant now) {
        Account account = new Account();
        account.type = AccountType.SYSTEM;
        account.code = code;
        account.currency = currency;
        account.balance = BigDecimal.ZERO.setScale(2);
        account.status = AccountStatus.ACTIVE;
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }

    void debit(BigDecimal amount, Instant now) {
        requireActive();
        BigDecimal newBalance = balance.subtract(amount);
        if (newBalance.signum() < 0 && !type.mayGoNegative()) {
            throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds in wallet " + id);
        }
        balance = newBalance;
        updatedAt = now;
    }

    void credit(BigDecimal amount, Instant now) {
        requireActive();
        balance = balance.add(amount);
        updatedAt = now;
    }

    public void freeze(Instant now) {
        status = AccountStatus.FROZEN;
        updatedAt = now;
    }

    private void requireActive() {
        if (status != AccountStatus.ACTIVE) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_ACTIVE, "Account " + id + " is " + status);
        }
    }

    public boolean isWallet() {
        return type == AccountType.WALLET;
    }

    public boolean isOwnedBy(long customerId) {
        return this.customerId != null && this.customerId == customerId;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public AccountType getType() {
        return type;
    }

    public String getCode() {
        return code;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
