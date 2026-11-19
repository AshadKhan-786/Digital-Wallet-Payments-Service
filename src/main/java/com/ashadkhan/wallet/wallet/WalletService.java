package com.ashadkhan.wallet.wallet;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.customer.CustomerRepository;
import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountRepository;
import com.ashadkhan.wallet.ledger.AccountType;
import com.ashadkhan.wallet.ledger.LedgerEntry;
import com.ashadkhan.wallet.ledger.LedgerEntryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wallet lifecycle and read models. Read routing: methods marked {@code readOnly = true} may be
 * served by a read replica (see ReadReplicaRoutingConfig); the balance is read from the primary so a
 * customer always sees the effect of the transfer they just made.
 */
@Service
public class WalletService {

    static final Duration DEFAULT_STATEMENT_RANGE = Duration.ofDays(30);
    static final Duration MAX_STATEMENT_RANGE = Duration.ofDays(366);

    private final AccountRepository accounts;
    private final CustomerRepository customers;
    private final LedgerEntryRepository entries;
    private final Clock clock;
    private final Set<String> supportedCurrencies;

    public WalletService(AccountRepository accounts, CustomerRepository customers, LedgerEntryRepository entries,
                         Clock clock, @Value("${wallet.supported-currencies}") Set<String> supportedCurrencies) {
        this.accounts = accounts;
        this.customers = customers;
        this.entries = entries;
        this.clock = clock;
        this.supportedCurrencies = supportedCurrencies;
    }

    @Transactional
    public WalletResponse open(long customerId, String currency) {
        if (!customers.existsById(customerId)) {
            throw new ApiException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer " + customerId + " not found");
        }
        if (!supportedCurrencies.contains(currency)) {
            throw new ApiException(ErrorCode.UNSUPPORTED_CURRENCY, "Currency " + currency + " is not supported");
        }
        if (accounts.existsByCustomerIdAndCurrencyAndType(customerId, currency, AccountType.WALLET)) {
            throw new ApiException(ErrorCode.WALLET_ALREADY_EXISTS, "Customer already has a " + currency + " wallet");
        }
        return WalletResponse.from(accounts.save(Account.openWallet(customerId, currency, clock.instant())));
    }

    /** Primary database on purpose (not readOnly): read-your-writes for the balance. */
    @Transactional
    public WalletResponse get(long customerId, long walletId) {
        return WalletResponse.from(requireOwnedWallet(customerId, walletId));
    }

    @Transactional(readOnly = true)
    public List<WalletResponse> list(long customerId) {
        return accounts.findByCustomerIdOrderByIdAsc(customerId).stream()
                .filter(Account::isWallet)
                .map(WalletResponse::from)
                .toList();
    }

    /** History tolerates a little replica lag, so this read may go to a replica. */
    @Transactional(readOnly = true)
    public StatementResponse statement(long customerId, long walletId, Instant from, Instant to, int page, int size) {
        Account wallet = requireOwnedWallet(customerId, walletId);
        Instant end = to != null ? to : clock.instant();
        Instant start = from != null ? from : end.minus(DEFAULT_STATEMENT_RANGE);
        if (!start.isBefore(end) || Duration.between(start, end).compareTo(MAX_STATEMENT_RANGE) > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "'from' must be before 'to' and at most 366 days apart");
        }
        Slice<LedgerEntry> slice = entries.findStatement(walletId, start, end, PageRequest.of(page, size));
        List<StatementResponse.Line> lines = slice.getContent().stream().map(StatementResponse.Line::from).toList();
        return new StatementResponse(walletId, wallet.getCurrency(), start, end, page, size, slice.hasNext(), lines);
    }

    /** Someone else's wallet is reported as "not found", so ids cannot be probed. */
    private Account requireOwnedWallet(long customerId, long walletId) {
        return accounts.findById(walletId)
                .filter(account -> account.isWallet() && account.isOwnedBy(customerId))
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND, "Wallet " + walletId + " not found"));
    }
}
