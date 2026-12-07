package com.ashadkhan.wallet.opsagent;

import java.math.BigDecimal;
import java.util.List;

import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountStatus;
import com.ashadkhan.wallet.ledger.EntryDirection;
import com.ashadkhan.wallet.ledger.LedgerEntry;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.payment.Payment;
import com.ashadkhan.wallet.payment.PaymentMethod;
import com.ashadkhan.wallet.payment.PaymentStatus;
import com.ashadkhan.wallet.refund.RefundView;

/**
 * What the payments-ops tools return to the LLM, serialised as JSON. Plain values only: amounts as
 * exact decimals, times as ISO-8601 text, no internal entities and no card or UPI details beyond the
 * masked instrument.
 */
public final class OpsViews {

    private OpsViews() {
    }

    public record WalletSnapshot(long walletId, long customerId, String currency, BigDecimal balance,
                                 AccountStatus status) {

        static WalletSnapshot of(Account wallet) {
            return new WalletSnapshot(wallet.getId(), wallet.getCustomerId(), wallet.getCurrency(),
                    wallet.getBalance(), wallet.getStatus());
        }
    }

    public record HistoryLine(long transactionId, TransactionType type, EntryDirection direction, BigDecimal amount,
                              BigDecimal balanceAfter, String description, String at) {

        static HistoryLine of(LedgerEntry entry) {
            return new HistoryLine(entry.getTransaction().getId(), entry.getTransaction().getType(),
                    entry.getDirection(), entry.getAmount(), entry.getBalanceAfter(),
                    entry.getTransaction().getDescription(), entry.getCreatedAt().toString());
        }
    }

    public record PaymentSummary(long paymentId, long customerId, PaymentMethod method, PaymentStatus status,
                                 BigDecimal amount, String currency, long destinationWalletId, String instrument,
                                 String gatewayReference, String failureReason, BigDecimal refundedAmount,
                                 String createdAt) {

        static PaymentSummary of(Payment payment) {
            return new PaymentSummary(payment.getId(), payment.getCustomerId(), payment.getMethod(),
                    payment.getStatus(), payment.getAmount(), payment.getCurrency(), payment.getDestinationWalletId(),
                    payment.getInstrument(), payment.getGatewayReference(), payment.getFailureReason(),
                    payment.getRefundedAmount(), payment.getCreatedAt().toString());
        }
    }

    /** A payment with what an investigation needs next to it: its ledger transaction and its refunds. */
    public record PaymentDetails(PaymentSummary payment, Long ledgerTransactionId, BigDecimal refundableAmount,
                                 String note, List<RefundView> refunds) {
    }

    /** Payments that look like the same purchase; {@code paymentIds} oldest first. */
    public record DuplicateGroup(List<Long> paymentIds, long destinationWalletId, PaymentMethod method,
                                 String instrument, BigDecimal amount, String currency, String firstAt,
                                 String lastAt, String explanation) {
    }

    /** The result of request_refund: the stored request, and a reminder of what happens next. */
    public record RefundRequested(RefundView refund, String nextStep) {
    }
}
