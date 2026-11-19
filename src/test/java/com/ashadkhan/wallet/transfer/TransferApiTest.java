package com.ashadkhan.wallet.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class TransferApiTest extends IntegrationTest {

    private long alice;
    private long bob;
    private long aliceWallet;
    private long bobWallet;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        bob = newCustomer();
        aliceWallet = openWallet(alice);
        bobWallet = openWallet(bob);
        fund(aliceWallet, "500.00");
    }

    @Test
    void transferMovesMoneyAndWritesOneDebitAndOneCredit() throws Exception {
        String body = transfer(alice, transferJson(aliceWallet, bobWallet, "120.50"))
                .andExpect(status().isCreated())
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "false"))
                .andExpect(jsonPath("$.fromWalletId").value(aliceWallet))
                .andExpect(jsonPath("$.toWalletId").value(bobWallet))
                .andExpect(jsonPath("$.amount").value(120.50))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andReturn().getResponse().getContentAsString();
        long transferId = json.readTree(body).get("transferId").asLong();

        assertThat(balance(aliceWallet)).isEqualByComparingTo("379.50");
        assertThat(balance(bobWallet)).isEqualByComparingTo("120.50");

        mvc.perform(get("/api/v1/wallets/{id}/statement", aliceWallet).header(ApiHeaders.USER_ID, alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].transactionId").value(transferId))
                .andExpect(jsonPath("$.entries[0].type").value("TRANSFER"))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.entries[0].balanceAfter").value(379.50))
                .andExpect(jsonPath("$.entries[1].direction").value("CREDIT"))
                .andExpect(jsonPath("$.entries[1].balanceAfter").value(500.00));
        mvc.perform(get("/api/v1/wallets/{id}/statement", bobWallet).header(ApiHeaders.USER_ID, bob))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.entries[0].balanceAfter").value(120.50));
        assertLedgerBalanced();
    }

    @Test
    void bothPartiesCanReadTheTransferButNobodyElse() throws Exception {
        String body = transfer(alice, transferJson(aliceWallet, bobWallet, "10.00"))
                .andReturn().getResponse().getContentAsString();
        long transferId = json.readTree(body).get("transferId").asLong();
        long stranger = newCustomer();

        mvc.perform(get("/api/v1/transfers/{id}", transferId).header(ApiHeaders.USER_ID, alice))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/transfers/{id}", transferId).header(ApiHeaders.USER_ID, bob))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/transfers/{id}", transferId).header(ApiHeaders.USER_ID, stranger))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
    }

    @Test
    void overdraftIsRejectedAndChangesNothing() throws Exception {
        transfer(alice, transferJson(aliceWallet, bobWallet, "500.01"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("500.00");
        assertThat(balance(bobWallet)).isEqualByComparingTo("0.00");
        assertLedgerBalanced();
    }

    @Test
    void cannotSpendFromSomeoneElsesWallet() throws Exception {
        transfer(bob, transferJson(aliceWallet, bobWallet, "1.00"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_NOT_FOUND"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("500.00");
    }

    @Test
    void cannotTransferToTheSameWallet() throws Exception {
        transfer(alice, transferJson(aliceWallet, aliceWallet, "1.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SAME_WALLET"));
    }

    @Test
    void currenciesMustMatch() throws Exception {
        long bobUsdWallet = openWallet(bob, "USD");

        transfer(alice, transferJson(aliceWallet, bobUsdWallet, "1.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CURRENCY_MISMATCH"));
    }

    @Test
    void frozenWalletCannotReceive() throws Exception {
        retryingTx.execute(() -> {
            accountRepository.findById(bobWallet).orElseThrow().freeze(Instant.now());
            return null;
        });

        transfer(alice, transferJson(aliceWallet, bobWallet, "1.00"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ACTIVE"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("500.00");
    }

    @Test
    void invalidAmountsAreRejected() throws Exception {
        transfer(alice, transferJson(aliceWallet, bobWallet, "10.999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.amount").exists());
        transfer(alice, transferJson(aliceWallet, bobWallet, "-5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void callerMustBeAuthenticated() throws Exception {
        mvc.perform(post("/api/v1/transfers")
                        .header(ApiHeaders.IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferJson(aliceWallet, bobWallet, "1.00")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void idempotencyKeyIsMandatory() throws Exception {
        mvc.perform(post("/api/v1/transfers")
                        .header(ApiHeaders.USER_ID, alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferJson(aliceWallet, bobWallet, "1.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_HEADER"));
    }

    private ResultActions transfer(long userId, String body) throws Exception {
        return mvc.perform(post("/api/v1/transfers")
                .header(ApiHeaders.USER_ID, userId)
                .header(ApiHeaders.IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
