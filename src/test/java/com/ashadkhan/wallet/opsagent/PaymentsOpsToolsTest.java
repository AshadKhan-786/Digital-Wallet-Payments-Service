package com.ashadkhan.wallet.opsagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.ashadkhan.wallet.audit.AuditLogService;
import com.ashadkhan.wallet.audit.AuditLogView;
import com.ashadkhan.wallet.audit.AuditOutcome;
import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.ledger.EntryDirection;
import com.ashadkhan.wallet.ledger.TransactionType;
import com.ashadkhan.wallet.opsagent.OpsViews.DuplicateGroup;
import com.ashadkhan.wallet.opsagent.OpsViews.HistoryLine;
import com.ashadkhan.wallet.opsagent.OpsViews.PaymentDetails;
import com.ashadkhan.wallet.opsagent.OpsViews.PaymentSummary;
import com.ashadkhan.wallet.opsagent.OpsViews.RefundRequested;
import com.ashadkhan.wallet.payment.PaymentMethod;
import com.ashadkhan.wallet.payment.PaymentRequest;
import com.ashadkhan.wallet.payment.PaymentResponse;
import com.ashadkhan.wallet.payment.PaymentService;
import com.ashadkhan.wallet.payment.PaymentStatus;
import com.ashadkhan.wallet.refund.RefundService;
import com.ashadkhan.wallet.refund.RefundStatus;
import com.ashadkhan.wallet.support.IntegrationTest;
import com.ashadkhan.wallet.transfer.TransferRequest;
import com.ashadkhan.wallet.transfer.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The agent's tools called directly; PaymentsOpsMcpServerTest calls them through a real MCP client. */
class PaymentsOpsToolsTest extends IntegrationTest {

    @Autowired
    private PaymentsOpsTools tools;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private RefundService refundService;
    @Autowired
    private AuditLogService audit;
    @Autowired
    private TransferService transferService;

    private long alice;
    private long aliceWallet;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        aliceWallet = openWallet(alice);
    }

    @Test
    void theAgentFindsADoubleChargeAndRequestsARefundThatAHumanMustApprove() {
        long first = upi("99.00", "alice@okbank").paymentId();
        long repeat = upi("99.00", "alice@okbank").paymentId(); // same payment, new Idempotency-Key
        upi("40.00", "alice@okbank");

        List<DuplicateGroup> duplicates = tools.findPossibleDuplicatePayments(alice, null, null);
        assertThat(duplicates).singleElement()
                .satisfies(group -> assertThat(group.paymentIds()).containsExactly(first, repeat));

        RefundRequested requested = tools.requestRefund(repeat, "99.00", "duplicate of payment " + first);
        assertThat(requested.refund().status()).isEqualTo(RefundStatus.PENDING_APPROVAL);
        assertThat(requested.refund().requestedBy()).isEqualTo(PaymentsOpsTools.AGENT);
        assertThat(requested.nextStep()).contains("No money has moved");
        assertThat(balance(aliceWallet)).as("requesting moves no money").isEqualByComparingTo("238.00");

        refundService.approve(requested.refund().refundId(), "operator:priya", "confirmed with the customer");
        assertThat(balance(aliceWallet)).isEqualByComparingTo("139.00");
        PaymentDetails details = tools.getPayment(repeat);
        assertThat(details.refundableAmount()).isEqualByComparingTo("0.00");
        assertThat(details.note()).isEqualTo("Fully refunded.");
        assertThat(details.refunds()).singleElement()
                .satisfies(refund -> assertThat(refund.status()).isEqualTo(RefundStatus.COMPLETED));
        assertLedgerBalanced();
    }

    @Test
    void everyToolCallIsAuditLoggedWithItsArguments() {
        long payment = upi("10.00", "alice@okbank").paymentId();

        tools.getPayment(payment);
        tools.requestRefund(payment, "10.00", "customer asked");

        List<AuditLogView> lines = audit.forTarget("payment:" + payment);
        assertThat(lines).extracting(AuditLogView::actor).containsOnly(PaymentsOpsTools.AGENT);
        assertThat(lines).extracting(AuditLogView::action).containsExactly("TOOL:get_payment", "TOOL:request_refund");
        assertThat(lines.get(1).details()).isEqualTo("paymentId=%d, amount=10.00, reason=customer asked".formatted(payment));
    }

    @Test
    void refusedCallsAreAuditedAndExplainedToTheModel() {
        assertThatThrownBy(() -> tools.getWalletBalance(999_999L))
                .isInstanceOf(ApiException.class).hasMessage("Wallet 999999 not found");
        assertThat(audit.forTarget("wallet:999999")).last().satisfies(line -> {
            assertThat(line.outcome()).isEqualTo(AuditOutcome.ERROR);
            assertThat(line.details()).endsWith("-> Wallet 999999 not found");
        });

        long declined = upi("20.00", "failure@okbank").paymentId();
        assertThatThrownBy(() -> tools.requestRefund(declined, "20.00", "customer says they were charged"))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.REFUND_NOT_ALLOWED);
        assertThatThrownBy(() -> tools.requestRefund(declined, "twenty", "x"))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(tools.getPayment(declined).note()).isEqualTo("Declined: no money moved, nothing to refund.");
    }

    @Test
    void findPaymentsFiltersByStatus() {
        upi("15.00", "alice@okbank");
        long declined = upi("25.00", "failure@okbank").paymentId();

        assertThat(tools.findPayments(alice, "failed", null)).extracting(PaymentSummary::paymentId)
                .containsExactly(declined);
        assertThat(tools.findPayments(alice, null, 1)).extracting(PaymentSummary::status)
                .containsExactly(PaymentStatus.SUCCEEDED, PaymentStatus.FAILED);
        assertThatThrownBy(() -> tools.findPayments(alice, "LOST", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> tools.findPayments(999_999L, null, null))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
    }

    @Test
    void historyAndBalanceComeFromTheLedger() {
        upi("70.00", "alice@okbank");
        long bobWallet = openWallet(newCustomer());
        transferService.transfer(alice, UUID.randomUUID().toString(),
                new TransferRequest(aliceWallet, bobWallet, new BigDecimal("20.00"), "INR", "lunch"));

        assertThat(tools.getWalletBalance(aliceWallet).balance()).isEqualByComparingTo("50.00");
        List<HistoryLine> history = tools.getTransactionHistory(aliceWallet, null);
        assertThat(history).extracting(HistoryLine::type, HistoryLine::direction).containsExactly(
                tuple(TransactionType.TRANSFER, EntryDirection.DEBIT),
                tuple(TransactionType.PAYMENT, EntryDirection.CREDIT));
        assertThat(history.get(0).balanceAfter()).isEqualByComparingTo("50.00");
    }

    private PaymentResponse upi(String amount, String upiId) {
        return paymentService.pay(alice, UUID.randomUUID().toString(), new PaymentRequest(PaymentMethod.UPI,
                new BigDecimal(amount), "INR", aliceWallet, null, upiId, null, null, null));
    }
}
