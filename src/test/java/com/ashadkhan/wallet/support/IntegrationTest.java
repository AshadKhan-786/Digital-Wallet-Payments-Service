package com.ashadkhan.wallet.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;

import com.ashadkhan.wallet.common.RetryingTransactionExecutor;
import com.ashadkhan.wallet.customer.CreateCustomerRequest;
import com.ashadkhan.wallet.customer.CustomerService;
import com.ashadkhan.wallet.ledger.AccountRepository;
import com.ashadkhan.wallet.ledger.IntegrityReport;
import com.ashadkhan.wallet.ledger.LedgerIntegrityService;
import com.ashadkhan.wallet.ledger.LedgerService;
import com.ashadkhan.wallet.ledger.Posting;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.wallet.WalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base class for tests that run the whole application (HTTP layer included) against in-memory H2.
 * All subclasses share one Spring context, so each test creates its own customers and wallets.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper json;
    @Autowired
    protected CustomerService customerService;
    @Autowired
    protected WalletService walletService;
    @Autowired
    protected LedgerService ledgerService;
    @Autowired
    protected AccountRepository accountRepository;
    @Autowired
    protected RetryingTransactionExecutor retryingTx;
    @Autowired
    protected LedgerIntegrityService integrity;

    protected long newCustomer() {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        return customerService.register(new CreateCustomerRequest("Test User", email, null)).id();
    }

    protected long openWallet(long customerId) {
        return openWallet(customerId, "INR");
    }

    protected long openWallet(long customerId, String currency) {
        return walletService.open(customerId, currency).walletId();
    }

    /** Credits an INR wallet from the UPI settlement account, exactly as a UPI top-up does. */
    protected void fund(long walletId, String amount) {
        long upiSettlement = accountRepository.findByCode("UPI_SETTLEMENT_INR").orElseThrow().getId();
        retryingTx.execute(() -> ledgerService.post(new Posting(TransactionType.PAYMENT,
                "TEST-FUNDING:" + UUID.randomUUID(), upiSettlement, walletId, new BigDecimal(amount), "INR",
                "Test top-up")));
    }

    protected BigDecimal balance(long walletId) {
        return accountRepository.findById(walletId).orElseThrow().getBalance();
    }

    protected void assertLedgerBalanced() {
        IntegrityReport report = integrity.check();
        assertThat(report.balanced()).as("ledger integrity report: %s", report).isTrue();
        assertThat(report.netSum()).isEqualByComparingTo("0");
    }

    protected static String transferJson(long fromWalletId, long toWalletId, String amount) {
        return """
                {"fromWalletId": %d, "toWalletId": %d, "amount": %s, "currency": "INR", "note": "test"}
                """.formatted(fromWalletId, toWalletId, amount);
    }
}
