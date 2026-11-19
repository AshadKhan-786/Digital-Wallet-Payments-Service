package com.ashadkhan.wallet.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.ashadkhan.wallet.customer.Customer;
import com.ashadkhan.wallet.customer.CustomerRepository;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.test.context.ActiveProfiles;

/** Repository-level tests on H2 (MySQL mode) with the real Flyway schema. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class LedgerRepositoryTest {

    private static final Instant T1 = Instant.parse("2026-11-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-11-02T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-11-03T10:00:00Z");

    @Autowired
    private AccountRepository accounts;
    @Autowired
    private LedgerTransactionRepository transactions;
    @Autowired
    private LedgerEntryRepository entries;
    @Autowired
    private CustomerRepository customers;
    @Autowired
    private TestEntityManager em;

    private Account alice;
    private Account bob;

    @BeforeEach
    void setUp() {
        long aliceId = customers.save(new Customer("Alice", "alice@example.com", null, T1)).getId();
        long bobId = customers.save(new Customer("Bob", "bob@example.com", null, T1)).getId();
        alice = accounts.save(Account.openWallet(aliceId, "INR", T1));
        bob = accounts.save(Account.openWallet(bobId, "INR", T1));
        alice.credit(new BigDecimal("1000.00"), T1); // seed balance directly; entries below are what we query
    }

    @Test
    void statementReturnsNewestFirstWithinTheRange() {
        post("R1", alice, bob, "10.00", T1);
        post("R2", alice, bob, "20.00", T2);
        post("R3", alice, bob, "30.00", T3);

        Slice<LedgerEntry> page = entries.findStatement(alice.getId(), T1, T3, PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(LedgerEntry::getAmount)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("20.00"), new BigDecimal("10.00")); // T3 is excluded (to is exclusive)
        assertThat(page.getContent()).allMatch(e -> e.getDirection() == EntryDirection.DEBIT);
        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void statementPagesWithoutCounting() {
        post("P1", alice, bob, "1.00", T1);
        post("P2", alice, bob, "2.00", T2);

        Slice<LedgerEntry> first = entries.findStatement(alice.getId(), T1, T3, PageRequest.of(0, 1));
        Slice<LedgerEntry> second = entries.findStatement(alice.getId(), T1, T3, PageRequest.of(1, 1));

        assertThat(first.hasNext()).isTrue();
        assertThat(first.getContent().get(0).getAmount()).isEqualByComparingTo("2.00");
        assertThat(second.hasNext()).isFalse();
        assertThat(second.getContent().get(0).getAmount()).isEqualByComparingTo("1.00");
    }

    @Test
    void referenceIsUniqueSoARequestCannotBePostedTwice() {
        post("SAME-REF", alice, bob, "5.00", T1);

        assertThatThrownBy(() -> post("SAME-REF", alice, bob, "5.00", T2))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void staleVersionIsRejectedInsteadOfOverwritingANewerBalance() {
        accounts.flush();
        em.detach(alice);                       // a copy read by "transaction A" (version 0)
        Account stale = alice;

        Account fresh = accounts.findById(stale.getId()).orElseThrow();
        fresh.credit(new BigDecimal("1.00"), T2); // "transaction B" commits first: version 0 -> 1
        accounts.flush();

        stale.credit(new BigDecimal("999.00"), T2);
        assertThatThrownBy(() -> accounts.saveAndFlush(stale))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void databaseRejectsANegativeWalletBalanceEvenIfCodeWereBypassed() {
        accounts.flush();

        assertThatThrownBy(() -> em.getEntityManager()
                .createNativeQuery("UPDATE accounts SET balance = -1 WHERE id = :id")
                .setParameter("id", bob.getId())
                .executeUpdate())
                .isInstanceOf(PersistenceException.class);
    }

    @Test
    void integrityQueriesSeeABalancedLedger() {
        // Balances must match entries, so build them only through postings here.
        Account upi = accounts.save(Account.systemAccount("TEST_SETTLEMENT", "INR", T1));
        Account carol = accounts.save(Account.openWallet(
                customers.save(new Customer("Carol", "carol@example.com", null, T1)).getId(), "INR", T1));
        post("I1", upi, carol, "75.00", T1);
        post("I2", carol, bob, "25.00", T2);
        accounts.flush();

        List<Long> unbalanced = entries.findUnbalancedTransactions();
        assertThat(unbalanced).isEmpty();
        assertThat(carol.getBalance()).isEqualByComparingTo("50.00");
        assertThat(upi.getBalance()).isEqualByComparingTo("-75.00");
    }

    private void post(String reference, Account from, Account to, String amount, Instant at) {
        BigDecimal value = new BigDecimal(amount);
        from.debit(value, at);
        to.credit(value, at);
        LedgerTransaction transaction = LedgerTransaction.of(
                new Posting(TransactionType.TRANSFER, reference, from.getId(), to.getId(), value, "INR", null), at);
        transaction.addEntry(from, EntryDirection.DEBIT, value, at);
        transaction.addEntry(to, EntryDirection.CREDIT, value, at);
        transaction.assertBalanced();
        transactions.saveAndFlush(transaction);
    }
}
