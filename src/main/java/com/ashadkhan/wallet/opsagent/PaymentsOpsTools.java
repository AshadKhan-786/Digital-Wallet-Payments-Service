package com.ashadkhan.wallet.opsagent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

import com.ashadkhan.wallet.audit.AuditLogService;
import com.ashadkhan.wallet.audit.AuditOutcome;
import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.customer.CustomerRepository;
import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountRepository;
import com.ashadkhan.wallet.ledger.LedgerEntryRepository;
import com.ashadkhan.wallet.opsagent.OpsViews.DuplicateGroup;
import com.ashadkhan.wallet.opsagent.OpsViews.HistoryLine;
import com.ashadkhan.wallet.opsagent.OpsViews.PaymentDetails;
import com.ashadkhan.wallet.opsagent.OpsViews.PaymentSummary;
import com.ashadkhan.wallet.opsagent.OpsViews.RefundRequested;
import com.ashadkhan.wallet.opsagent.OpsViews.WalletSnapshot;
import com.ashadkhan.wallet.payment.Payment;
import com.ashadkhan.wallet.payment.PaymentRepository;
import com.ashadkhan.wallet.payment.PaymentStatus;
import com.ashadkhan.wallet.refund.RefundService;
import com.ashadkhan.wallet.refund.RefundView;
import org.springaicommunity.mcp.annotation.McpTool;
import org.springaicommunity.mcp.annotation.McpTool.McpAnnotations;
import org.springaicommunity.mcp.annotation.McpToolParam;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * The payments-ops agent's tools, served over MCP (Model Context Protocol) at /mcp. An LLM client
 * (any MCP client) uses them to investigate failed or duplicate payments and to ask for
 * refunds. Guardrails:
 * <ul>
 *   <li>Every tool reads, except request_refund, and that one only creates a PENDING_APPROVAL
 *       request: the agent has no tool that moves money. A human approves or rejects the refund
 *       through /api/v1/admin/refunds, and the requester can never approve its own request.</li>
 *   <li>Every call, its arguments and its outcome are written to the audit log as
 *       {@value #AGENT}.</li>
 *   <li>Results carry masked instruments only (card last four, masked UPI id), never card data.</li>
 * </ul>
 */
@Component
public class PaymentsOpsTools {

    /** The actor recorded in the audit log and on refund requests the agent makes. */
    public static final String AGENT = "agent:payments-ops";

    static final int MAX_HISTORY = 100;
    static final int MAX_PAYMENTS = 200;
    static final int MAX_LOOKBACK_HOURS = 24 * 30;
    static final int DEFAULT_LOOKBACK_HOURS = 72;
    static final int DEFAULT_DUPLICATE_WINDOW_MINUTES = 10;

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;
    private final PaymentRepository payments;
    private final CustomerRepository customers;
    private final RefundService refunds;
    private final AuditLogService audit;
    private final Clock clock;

    public PaymentsOpsTools(AccountRepository accounts, LedgerEntryRepository entries, PaymentRepository payments,
                            CustomerRepository customers, RefundService refunds, AuditLogService audit, Clock clock) {
        this.accounts = accounts;
        this.entries = entries;
        this.payments = payments;
        this.customers = customers;
        this.refunds = refunds;
        this.audit = audit;
        this.clock = clock;
    }

    @McpTool(name = "get_wallet_balance",
            description = "Current balance and status of a customer's wallet.",
            annotations = @McpAnnotations(title = "Wallet balance", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public WalletSnapshot getWalletBalance(
            @McpToolParam(description = "Wallet id", required = true) Long walletId) {
        return audited("get_wallet_balance", "wallet:" + walletId, "walletId=" + walletId,
                () -> WalletSnapshot.of(wallet(walletId)));
    }

    @McpTool(name = "get_transaction_history",
            description = "A wallet's latest ledger entries, newest first: transfers, payments and refunds, "
                    + "each with its direction (DEBIT takes money out, CREDIT puts it in) and the balance after it.",
            annotations = @McpAnnotations(title = "Transaction history", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public List<HistoryLine> getTransactionHistory(
            @McpToolParam(description = "Wallet id", required = true) Long walletId,
            @McpToolParam(description = "How many entries, 1-100 (default 20)", required = false) Integer limit) {
        int size = clamp(limit, 20, 1, MAX_HISTORY);
        return audited("get_transaction_history", "wallet:" + walletId, "walletId=%d, limit=%d".formatted(walletId, size),
                () -> {
                    wallet(walletId);
                    return entries.findLatest(walletId, PageRequest.of(0, size)).stream().map(HistoryLine::of).toList();
                });
    }

    @McpTool(name = "get_payment",
            description = "One payment in full: status, method, masked instrument, gateway reference, failure "
                    + "reason, how much is already refunded, and its refunds.",
            annotations = @McpAnnotations(title = "Payment details", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public PaymentDetails getPayment(@McpToolParam(description = "Payment id", required = true) Long paymentId) {
        return audited("get_payment", "payment:" + paymentId, "paymentId=" + paymentId, () -> {
            Payment payment = payments.findById(paymentId)
                    .orElseThrow(() -> new ApiException(ErrorCode.PAYMENT_NOT_FOUND, "Payment " + paymentId + " not found"));
            return new PaymentDetails(PaymentSummary.of(payment), payment.getLedgerTransactionId(),
                    payment.getStatus() == PaymentStatus.SUCCEEDED ? payment.refundableAmount() : BigDecimal.ZERO,
                    explain(payment), refunds.forPayment(paymentId));
        });
    }

    @McpTool(name = "find_payments",
            description = "A customer's payments in a recent period, oldest first (at most 200), optionally only "
                    + "one status: SUCCEEDED, FAILED or PENDING.",
            annotations = @McpAnnotations(title = "Find payments", readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public List<PaymentSummary> findPayments(
            @McpToolParam(description = "Customer id", required = true) Long customerId,
            @McpToolParam(description = "SUCCEEDED, FAILED or PENDING; omit for all", required = false) String status,
            @McpToolParam(description = "Look back this many hours, 1-720 (default 72)", required = false) Integer sinceHours) {
        int hours = clamp(sinceHours, DEFAULT_LOOKBACK_HOURS, 1, MAX_LOOKBACK_HOURS);
        return audited("find_payments", "customer:" + customerId,
                "customerId=%d, status=%s, sinceHours=%d".formatted(customerId, status, hours), () -> {
                    PaymentStatus only = status == null || status.isBlank() ? null : paymentStatus(status);
                    return recentPayments(customerId, hours).stream()
                            .filter(payment -> only == null || payment.getStatus() == only)
                            .map(PaymentSummary::of)
                            .toList();
                });
    }

    @McpTool(name = "find_possible_duplicate_payments",
            description = "Groups of a customer's SUCCEEDED payments that look like the same purchase charged more "
                    + "than once: same wallet, method, instrument, amount and currency, close together in time, each "
                    + "sent with a different Idempotency-Key (so the service could not tell they were the same).",
            annotations = @McpAnnotations(title = "Find duplicate payments", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public List<DuplicateGroup> findPossibleDuplicatePayments(
            @McpToolParam(description = "Customer id", required = true) Long customerId,
            @McpToolParam(description = "Most minutes between two payments of a group, 1-1440 (default 10)",
                    required = false) Integer windowMinutes,
            @McpToolParam(description = "Look back this many hours, 1-720 (default 72)", required = false) Integer sinceHours) {
        int window = clamp(windowMinutes, DEFAULT_DUPLICATE_WINDOW_MINUTES, 1, 24 * 60);
        int hours = clamp(sinceHours, DEFAULT_LOOKBACK_HOURS, 1, MAX_LOOKBACK_HOURS);
        return audited("find_possible_duplicate_payments", "customer:" + customerId,
                "customerId=%d, windowMinutes=%d, sinceHours=%d".formatted(customerId, window, hours),
                () -> DuplicatePaymentDetector.find(recentPayments(customerId, hours), Duration.ofMinutes(window)));
    }

    @McpTool(name = "request_refund",
            description = "Asks a human operator to refund all or part of a SUCCEEDED payment. This does NOT move "
                    + "money: it creates a request in PENDING_APPROVAL that an operator approves or rejects. At most "
                    + "one pending request per payment. Give the evidence in the reason (payment ids, what you found).",
            annotations = @McpAnnotations(title = "Request a refund (needs human approval)", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = false, openWorldHint = false))
    public RefundRequested requestRefund(
            @McpToolParam(description = "Payment id", required = true) Long paymentId,
            @McpToolParam(description = "Amount as an exact decimal string in the payment's currency, e.g. \"250.00\"",
                    required = true) String amount,
            @McpToolParam(description = "Why, with the evidence: e.g. \"duplicate of payment 41: same UPI collect "
                    + "6 seconds later\"", required = true) String reason) {
        return audited("request_refund", "payment:" + paymentId,
                "paymentId=%d, amount=%s, reason=%s".formatted(paymentId, amount, reason), () -> {
                    RefundView refund = refunds.request(paymentId, money(amount), reason, AGENT);
                    return new RefundRequested(refund, "Refund " + refund.refundId() + " is waiting for a human "
                            + "operator's approval. No money has moved yet: tell the customer the refund is under "
                            + "review, not that it is done.");
                });
    }

    private Account wallet(Long walletId) {
        return accounts.findById(walletId)
                .filter(Account::isWallet)
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND, "Wallet " + walletId + " not found"));
    }

    private List<Payment> recentPayments(long customerId, int hours) {
        if (!customers.existsById(customerId)) {
            throw new ApiException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer " + customerId + " not found");
        }
        Instant since = clock.instant().minus(Duration.ofHours(hours));
        return payments.findByCustomerIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAscIdAsc(customerId, since,
                Limit.of(MAX_PAYMENTS));
    }

    /** One line that tells the model what the payment's state means for the customer. */
    static String explain(Payment payment) {
        return switch (payment.getStatus()) {
            case SUCCEEDED -> payment.refundableAmount().signum() == 0
                    ? "Fully refunded."
                    : "Money moved: the wallet was credited and the ledger transaction is posted.";
            case PENDING -> "Outcome unknown: the payment network did not answer. Do not refund; reconciliation "
                    + "with the network decides it.";
            case FAILED -> payment.getGatewayReference() != null
                    ? "The network authorised the money but the ledger refused it, so the customer may have been "
                    + "charged without the wallet being credited. Operations must reverse the authorisation "
                    + "(this is not a wallet refund)."
                    : "Declined: no money moved, nothing to refund.";
        };
    }

    private <T> T audited(String tool, String target, String arguments, Supplier<T> call) {
        try {
            T result = call.get();
            audit.record(AGENT, "TOOL:" + tool, target, arguments, AuditOutcome.OK);
            return result;
        } catch (RuntimeException e) {
            audit.record(AGENT, "TOOL:" + tool, target, arguments + " -> " + e.getMessage(), AuditOutcome.ERROR);
            throw e;
        }
    }

    private static BigDecimal money(String amount) {
        try {
            return new BigDecimal(amount == null ? "" : amount.strip());
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "amount must be a decimal number such as 250.00");
        }
    }

    private static PaymentStatus paymentStatus(String status) {
        try {
            return PaymentStatus.valueOf(status.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "status must be SUCCEEDED, FAILED or PENDING");
        }
    }

    private static int clamp(Integer value, int fallback, int min, int max) {
        return value == null ? fallback : Math.max(min, Math.min(max, value));
    }
}
