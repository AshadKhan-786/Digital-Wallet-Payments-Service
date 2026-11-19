package com.ashadkhan.wallet.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

/**
 * One business event that moved money (a journal entry in accounting terms). It owns the
 * {@link LedgerEntry} lines, which must balance: total debits equal total credits.
 */
@Entity
@Table(name = "ledger_transactions")
public class LedgerTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionType type;

    /** Business reference, unique across the ledger, so the same request can never be posted twice. */
    @Column(nullable = false, length = 120, unique = true)
    private String reference;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 255)
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "transaction", cascade = CascadeType.PERSIST)
    @OrderBy("id")
    private List<LedgerEntry> entries = new ArrayList<>();

    protected LedgerTransaction() {
        // for JPA
    }

    static LedgerTransaction of(Posting posting, Instant now) {
        LedgerTransaction transaction = new LedgerTransaction();
        transaction.type = posting.type();
        transaction.reference = posting.reference();
        transaction.amount = posting.amount();
        transaction.currency = posting.currency();
        transaction.description = posting.description();
        transaction.createdAt = now;
        return transaction;
    }

    /** Records one side of the posting; {@code balanceAfter} is the account balance once this entry applies. */
    void addEntry(Account account, EntryDirection direction, BigDecimal entryAmount, Instant now) {
        entries.add(new LedgerEntry(this, account.getId(), direction, entryAmount, account.getBalance(), now));
    }

    /** The double-entry rule: a transaction's entries must cancel out exactly. */
    void assertBalanced() {
        BigDecimal net = entries.stream()
                .map(LedgerEntry::signedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (entries.size() < 2 || net.signum() != 0) {
            throw new IllegalStateException("Unbalanced ledger transaction " + reference + ": net " + net);
        }
    }

    public LedgerEntry debitEntry() {
        return entry(EntryDirection.DEBIT);
    }

    public LedgerEntry creditEntry() {
        return entry(EntryDirection.CREDIT);
    }

    private LedgerEntry entry(EntryDirection direction) {
        return entries.stream()
                .filter(e -> e.getDirection() == direction)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No " + direction + " entry in transaction " + id));
    }

    public Long getId() {
        return id;
    }

    public TransactionType getType() {
        return type;
    }

    public String getReference() {
        return reference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<LedgerEntry> getEntries() {
        return Collections.unmodifiableList(entries);
    }
}
