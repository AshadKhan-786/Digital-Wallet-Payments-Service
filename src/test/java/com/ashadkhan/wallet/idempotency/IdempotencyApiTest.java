package com.ashadkhan.wallet.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.ledger.LedgerTransactionRepository;
import com.ashadkhan.wallet.support.IntegrationTest;
import com.ashadkhan.wallet.transfer.TransferRequest;
import com.ashadkhan.wallet.transfer.TransferResponse;
import com.ashadkhan.wallet.transfer.TransferService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Idempotency-Key end to end: HTTP layer, JPA store and the ledger's unique reference together. */
class IdempotencyApiTest extends IntegrationTest {

    @Autowired
    private IdempotencyService idempotencyService;
    @Autowired
    private TransferService transferService;
    @Autowired
    private LedgerTransactionRepository transactions;

    private long alice;
    private long aliceWallet;
    private long bobWallet;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        aliceWallet = openWallet(alice);
        bobWallet = openWallet(newCustomer());
        fund(aliceWallet, "1000.00");
    }

    @Test
    void retryWithTheSameKeyReplaysTheResponseAndChargesOnce() throws Exception {
        String key = UUID.randomUUID().toString();

        String first = transfer(key, "100.00")
                .andExpect(status().isCreated())
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "false"))
                .andReturn().getResponse().getContentAsString();
        String retry = transfer(key, "100.00")
                .andExpect(status().isCreated())
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(retry)).isEqualTo(json.readTree(first));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("900.00");
        assertThat(balance(bobWallet)).isEqualByComparingTo("100.00");
    }

    @Test
    void keyReusedWithADifferentBodyIsRejected() throws Exception {
        String key = UUID.randomUUID().toString();
        transfer(key, "100.00").andExpect(status().isCreated());

        transfer(key, "250.00")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("900.00");
    }

    @Test
    void failedRequestDoesNotBurnTheKey() throws Exception {
        String key = UUID.randomUUID().toString();
        transfer(key, "5000.00")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        fund(aliceWallet, "5000.00");
        transfer(key, "5000.00")
                .andExpect(status().isCreated())
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "false"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("1000.00");
    }

    @Test
    void malformedKeyIsRejected() throws Exception {
        transfer("not a valid key!", "1.00")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    }

    /** 20 copies of one request arrive at the same instant (e.g. a client retrying aggressively). */
    @Test
    void concurrentDuplicatesMoveMoneyExactlyOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        TransferRequest request = new TransferRequest(aliceWallet, bobWallet, new BigDecimal("40.00"), "INR", "dup");
        int copies = 20;
        ExecutorService pool = Executors.newFixedThreadPool(copies);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    return idempotencyService.execute("transfer:" + alice, key, request, TransferResponse.class,
                            () -> transferService.transfer(alice, key, request));
                } catch (ApiException e) {
                    return e.code();
                }
            }));
        }
        start.countDown();
        List<Object> outcomes = new ArrayList<>();
        for (Future<Object> future : futures) {
            outcomes.add(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        List<IdempotentResult<?>> successes = outcomes.stream()
                .filter(IdempotentResult.class::isInstance).<IdempotentResult<?>>map(o -> (IdempotentResult<?>) o).toList();
        assertThat(successes.stream().filter(r -> !r.replayed())).hasSize(1);
        assertThat(successes.stream().map(r -> ((TransferResponse) r.body()).transferId()).distinct()).hasSize(1);
        assertThat(outcomes.stream().filter(o -> !(o instanceof IdempotentResult)))
                .allMatch(ErrorCode.REQUEST_IN_PROGRESS::equals);
        assertThat(transactions.findByReference("TRF:" + alice + ":" + key)).isPresent();
        assertThat(balance(aliceWallet)).isEqualByComparingTo("960.00");
        assertLedgerBalanced();
    }

    private ResultActions transfer(String key, String amount) throws Exception {
        return mvc.perform(post("/api/v1/transfers")
                .header(ApiHeaders.USER_ID, alice)
                .header(ApiHeaders.IDEMPOTENCY_KEY, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(transferJson(aliceWallet, bobWallet, amount)));
    }
}
