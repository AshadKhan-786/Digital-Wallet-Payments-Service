package com.ashadkhan.wallet.payment;

import java.time.Clock;
import java.util.Optional;
import java.util.function.Consumer;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.common.RetryingTransactionExecutor;
import com.ashadkhan.wallet.idempotency.IdempotencyKeys;
import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountRepository;
import com.ashadkhan.wallet.ledger.AccountStatus;
import com.ashadkhan.wallet.ledger.LedgerService;
import com.ashadkhan.wallet.ledger.LedgerTransaction;
import com.ashadkhan.wallet.ledger.Posting;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.outbox.OutboxWriter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payments into a wallet, whatever the method:
 * <ol>
 *   <li>check the destination wallet and the method's details (4xx before anything is stored);</li>
 *   <li>record the payment as PENDING, so an external charge can never go unrecorded;</li>
 *   <li>authorise with the external network, outside any DB transaction;</li>
 *   <li>post debit/credit to the ledger and mark the payment SUCCEEDED, in one transaction;
 *       a decline or a ledger rejection marks it FAILED instead.</li>
 * </ol>
 */
@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final AccountRepository accounts;
    private final LedgerService ledger;
    private final PaymentStrategyFactory strategies;
    private final RetryingTransactionExecutor retryingTx;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, AccountRepository accounts, LedgerService ledger,
                          PaymentStrategyFactory strategies, RetryingTransactionExecutor retryingTx,
                          OutboxWriter outbox, PlatformTransactionManager transactionManager, Clock clock) {
        this.payments = payments;
        this.accounts = accounts;
        this.ledger = ledger;
        this.strategies = strategies;
        this.retryingTx = retryingTx;
        this.outbox = outbox;
        this.tx = new TransactionTemplate(transactionManager); // read-write: always the primary database
        this.clock = clock;
    }

    /** Not @Transactional: it spans a network call and several short transactions. */
    public PaymentResponse pay(long payerId, String idempotencyKey, PaymentRequest request) {
        IdempotencyKeys.requireValid(idempotencyKey);
        String reference = "PAY:" + payerId + ":" + idempotencyKey;
        Optional<PaymentResponse> existing = findByReference(reference);
        if (existing.isPresent()) {
            return existing.get(); // an earlier attempt with this key created it: never charge twice
        }

        requirePayableWallet(request);
        PaymentStrategy strategy = strategies.forMethod(request.method());
        String instrument = strategy.validate(payerId, request);

        long paymentId;
        try {
            paymentId = tx.execute(status ->
                    payments.save(Payment.pending(reference, payerId, request, clock.instant())).getId());
        } catch (DataIntegrityViolationException e) {
            return findByReference(reference).orElseThrow(() -> e); // a concurrent attempt created it first
        }

        FundingSource source;
        try {
            source = strategy.authorize(payerId, request, reference);
        } catch (PaymentDeclinedException e) {
            return finish(paymentId, payment -> payment.fail(instrument, null, e.getMessage(), clock.instant()));
        }
        // Any other exception (e.g. a gateway timeout) leaves the payment PENDING: the outcome is
        // unknown, and a reconciliation job must ask the network before deciding.

        try {
            return retryingTx.execute(lockMode -> {
                Payment payment = payments.findById(paymentId).orElseThrow();
                LedgerTransaction posted = ledger.post(new Posting(TransactionType.PAYMENT, reference,
                        source.accountId(), request.destinationWalletId(), request.amount(), request.currency(),
                        describe(request)), lockMode);
                payment.succeed(source, posted.getId(), clock.instant());
                recordEvent(payment);
                return PaymentResponse.from(payment);
            });
        } catch (ApiException e) {
            // The ledger refused (e.g. INSUFFICIENT_FUNDS for a wallet payment). For UPI and cards the
            // network had already authorised the money, so the failed payment keeps the gateway
            // reference: that is what operations need to reverse the authorisation.
            return finish(paymentId, payment ->
                    payment.fail(source.instrument(), source.gatewayReference(), e.getMessage(), clock.instant()));
        }
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(long customerId, long paymentId) {
        return payments.findById(paymentId)
                .filter(payment -> payment.getCustomerId() == customerId)
                .map(PaymentResponse::from)
                .orElseThrow(() -> new ApiException(ErrorCode.PAYMENT_NOT_FOUND, "Payment " + paymentId + " not found"));
    }

    private void requirePayableWallet(PaymentRequest request) {
        Account destination = accounts.findById(request.destinationWalletId())
                .filter(Account::isWallet)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND,
                        "Wallet " + request.destinationWalletId() + " not found"));
        if (!destination.getCurrency().equals(request.currency())) {
            throw new ApiException(ErrorCode.CURRENCY_MISMATCH,
                    "Wallet " + destination.getId() + " holds " + destination.getCurrency());
        }
        if (destination.getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_ACTIVE, "Wallet " + destination.getId() + " is not active");
        }
    }

    private PaymentResponse finish(long paymentId, Consumer<Payment> outcome) {
        return retryingTx.execute(() -> {
            Payment payment = payments.findById(paymentId).orElseThrow();
            outcome.accept(payment);
            recordEvent(payment);
            return PaymentResponse.from(payment);
        });
    }

    /** In the same transaction as the status change: PAYMENT_SUCCEEDED or PAYMENT_FAILED. */
    private void recordEvent(Payment payment) {
        PaymentCompletedEvent event = PaymentCompletedEvent.from(payment);
        outbox.append("payment", payment.getId(), event.type(), event);
    }

    private Optional<PaymentResponse> findByReference(String reference) {
        return tx.execute(status -> payments.findByReference(reference).map(PaymentResponse::from));
    }

    private static String describe(PaymentRequest request) {
        return request.description() != null ? request.description() : "Payment via " + request.method();
    }
}
