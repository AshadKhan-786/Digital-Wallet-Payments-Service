package com.ashadkhan.wallet.refund;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.ashadkhan.wallet.audit.AuditLogService;
import com.ashadkhan.wallet.audit.AuditLogView;
import com.ashadkhan.wallet.audit.AuditOutcome;
import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

class RefundApiTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AuditLogService audit;
    @Autowired
    private RefundService refundService;

    private long alice;
    private long aliceWallet;
    private long upiSettlement;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        aliceWallet = openWallet(alice);
        upiSettlement = accountRepository.findByCode("UPI_SETTLEMENT_INR").orElseThrow().getId();
    }

    @Test
    void anApprovedRefundReversesThePaymentInTheLedger() throws Exception {
        long payment = upiTopUp("250.00");
        BigDecimal settlementBefore = balance(upiSettlement);

        long refund = id(requestRefund("ravi", payment, "100.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.requestedBy").value("operator:ravi")));
        assertThat(balance(aliceWallet)).as("a request moves no money").isEqualByComparingTo("250.00");

        decide(refund, "approve", "priya", "{\"note\":\"customer was charged twice\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.decidedBy").value("operator:priya"))
                .andExpect(jsonPath("$.ledgerTransactionId").isNumber());

        assertThat(balance(aliceWallet)).isEqualByComparingTo("150.00");
        assertThat(balance(upiSettlement)).isEqualByComparingTo(settlementBefore.add(new BigDecimal("100.00")));
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payments WHERE id = ?", BigDecimal.class, payment))
                .isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE aggregate_type = 'refund' "
                + "AND aggregate_id = ? AND event_type = 'REFUND_COMPLETED'", Integer.class, String.valueOf(refund)))
                .as("the receipt event is written in the same transaction").isEqualTo(1);
        assertThat(audit.forTarget("refund:" + refund)).extracting(AuditLogView::actor, AuditLogView::action)
                .containsExactly(tuple("operator:ravi", "REFUND_REQUESTED"),
                        tuple("operator:priya", "REFUND_APPROVED"));
        assertLedgerBalanced();
    }

    @Test
    void theRequesterCannotApproveTheirOwnRefund() throws Exception {
        long refund = id(requestRefund("ravi", upiTopUp("250.00"), "50.00"));

        decide(refund, "approve", "ravi", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELF_APPROVAL_NOT_ALLOWED"));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("250.00");
        assertThat(audit.forTarget("refund:" + refund)).last().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("REFUND_APPROVAL_REFUSED");
            assertThat(entry.outcome()).isEqualTo(AuditOutcome.ERROR);
        });
    }

    @Test
    void aPaymentIsNeverRefundedForMoreThanWasPaid() throws Exception {
        long payment = upiTopUp("250.00");

        requestRefund("ravi", payment, "250.01")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_PAYMENT"));

        approve(id(requestRefund("ravi", payment, "200.00")));
        requestRefund("ravi", payment, "50.01")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Payment " + payment + " has only INR 50.00 left to refund"));
        approve(id(requestRefund("ravi", payment, "50.00")));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("0.00");
        assertLedgerBalanced();
    }

    @Test
    void onlyOneRefundOfAPaymentCanWaitForApprovalAtATime() throws Exception {
        long payment = upiTopUp("250.00");
        requestRefund("ravi", payment, "10.00").andExpect(status().isCreated());

        requestRefund("ravi", payment, "10.00")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_ALREADY_PENDING"));
    }

    @Test
    void aDeclinedPaymentCannotBeRefunded() throws Exception {
        long declined = id(pay(upiJson("100.00", "failure@okbank")).andExpect(jsonPath("$.status").value("FAILED")),
                "paymentId");

        requestRefund("ravi", declined, "100.00")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_ALLOWED"));
    }

    @Test
    void aRejectedRefundMovesNoMoneyAndCannotBeApprovedLater() throws Exception {
        long refund = id(requestRefund("ravi", upiTopUp("250.00"), "250.00"));

        decide(refund, "reject", "priya", "{\"note\":\"the customer received the goods\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.decisionNote").value("the customer received the goods"));
        decide(refund, "approve", "priya", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_PENDING"));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("250.00");
    }

    @Test
    void approvalFailsWithoutSideEffectsWhenTheMoneyIsAlreadySpent() throws Exception {
        long payment = upiTopUp("250.00");
        long bobWallet = openWallet(newCustomer());
        transferOut(bobWallet, "200.00");
        long refund = id(requestRefund("ravi", payment, "100.00"));

        decide(refund, "approve", "priya", null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        assertThat(refundService.get(refund).status()).isEqualTo(RefundStatus.PENDING_APPROVAL);
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payments WHERE id = ?", BigDecimal.class, payment))
                .isEqualByComparingTo("0.00");
        assertThat(balance(aliceWallet)).isEqualByComparingTo("50.00");
        assertLedgerBalanced();
    }

    @Test
    void twoOperatorsApprovingAtTheSameMomentRefundOnce() throws Exception {
        long refund = id(requestRefund("ravi", upiTopUp("250.00"), "100.00"));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<RefundView>> results = new ArrayList<>();
            for (String operator : List.of("operator:priya", "operator:sam")) {
                results.add(pool.submit(() -> {
                    start.await();
                    return refundService.approve(refund, operator, null);
                }));
            }
            start.countDown();
            int completed = 0;
            int refused = 0;
            for (Future<RefundView> result : results) {
                try {
                    assertThat(result.get().status()).isEqualTo(RefundStatus.COMPLETED);
                    completed++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApiException.class);
                    assertThat(((ApiException) e.getCause()).code()).isEqualTo(ErrorCode.REFUND_NOT_PENDING);
                    refused++;
                }
            }
            assertThat(completed).isEqualTo(1);
            assertThat(refused).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(balance(aliceWallet)).isEqualByComparingTo("150.00");
        assertLedgerBalanced();
    }

    @Test
    void theApprovalQueueListsPendingRefundsOldestFirst() throws Exception {
        long first = id(requestRefund("ravi", upiTopUp("10.00"), "10.00"));
        long second = id(requestRefund("ravi", upiTopUp("20.00"), "20.00"));

        String body = mvc.perform(get("/api/v1/admin/refunds").param("status", "PENDING_APPROVAL").param("limit", "200"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Long> ids = new ArrayList<>();
        json.readTree(body).forEach(node -> ids.add(node.get("refundId").asLong()));
        assertThat(ids).containsSubsequence(first, second);
    }

    @Test
    void anOperatorIdIsRequired() throws Exception {
        mvc.perform(post("/api/v1/admin/refunds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refundJson(1, "1.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_HEADER"));
        requestRefund("not valid!", 1, "1.00")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private long upiTopUp(String amount) throws Exception {
        return id(pay(upiJson(amount, "alice@okbank")).andExpect(jsonPath("$.status").value("SUCCEEDED")), "paymentId");
    }

    private ResultActions pay(String body) throws Exception {
        return mvc.perform(post("/api/v1/payments")
                .header(ApiHeaders.USER_ID, alice)
                .header(ApiHeaders.IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void transferOut(long toWallet, String amount) throws Exception {
        mvc.perform(post("/api/v1/transfers")
                        .header(ApiHeaders.USER_ID, alice)
                        .header(ApiHeaders.IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferJson(aliceWallet, toWallet, amount)))
                .andExpect(status().isCreated());
    }

    private ResultActions requestRefund(String operator, long paymentId, String amount) throws Exception {
        return mvc.perform(post("/api/v1/admin/refunds")
                .header(ApiHeaders.OPERATOR_ID, operator)
                .contentType(MediaType.APPLICATION_JSON)
                .content(refundJson(paymentId, amount)));
    }

    private ResultActions decide(long refundId, String decision, String operator, String body) throws Exception {
        var request = post("/api/v1/admin/refunds/{id}/{decision}", refundId, decision)
                .header(ApiHeaders.OPERATOR_ID, operator);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private void approve(long refundId) throws Exception {
        decide(refundId, "approve", "priya", null).andExpect(status().isOk());
    }

    private long id(ResultActions result) throws Exception {
        return id(result, "refundId");
    }

    private long id(ResultActions result, String field) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get(field).asLong();
    }

    private String upiJson(String amount, String upiId) {
        return """
                {"method":"UPI","amount":%s,"currency":"INR","destinationWalletId":%d,"upiId":"%s"}
                """.formatted(amount, aliceWallet, upiId);
    }

    private static String refundJson(long paymentId, String amount) {
        return """
                {"paymentId":%d,"amount":%s,"reason":"customer reported a duplicate charge"}
                """.formatted(paymentId, amount);
    }
}
