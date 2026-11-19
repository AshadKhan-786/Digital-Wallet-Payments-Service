package com.ashadkhan.wallet.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import com.ashadkhan.wallet.card.CardVaultService;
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

class PaymentApiTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CardVaultService cardVault;

    private long alice;
    private long aliceWallet;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        aliceWallet = openWallet(alice);
    }

    @Test
    void upiTopUpCreditsTheWalletFromTheUpiSettlementAccount() throws Exception {
        long upiSettlement = accountRepository.findByCode("UPI_SETTLEMENT_INR").orElseThrow().getId();
        BigDecimal settlementBefore = balance(upiSettlement);

        pay(alice, upi(aliceWallet, "250.00", "alice@okbank"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.method").value("UPI"))
                .andExpect(jsonPath("$.instrument").value("upi:a***@okbank"))
                .andExpect(jsonPath("$.gatewayReference").isNotEmpty())
                .andExpect(jsonPath("$.ledgerTransactionId").isNumber());

        assertThat(balance(aliceWallet)).isEqualByComparingTo("250.00");
        assertThat(balance(upiSettlement)).isEqualByComparingTo(settlementBefore.subtract(new BigDecimal("250.00")));
        assertLedgerBalanced();
    }

    @Test
    void declinedUpiCollectIsRecordedAsFailedAndMovesNoMoney() throws Exception {
        pay(alice, upi(aliceWallet, "100.00", "failure@okbank"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("UPI collect declined: payer declined the collect request"))
                .andExpect(jsonPath("$.ledgerTransactionId").doesNotExist());

        assertThat(balance(aliceWallet)).isEqualByComparingTo("0.00");
    }

    @Test
    void invalidUpiIdIsRejectedAndNothingIsRecorded() throws Exception {
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class);

        pay(alice, upi(aliceWallet, "100.00", "not-a-upi-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_DETAILS"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class)).isEqualTo(before);
    }

    @Test
    void cardPaymentWithASavedCard() throws Exception {
        long cardId = saveCard(alice, "4242424242424242");

        pay(alice, card(aliceWallet, "99.99", cardId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.instrument").value("card:VISA ****4242"));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("99.99");
        assertLedgerBalanced();
    }

    @Test
    void declinedCardIsRecordedAsFailed() throws Exception {
        long cardId = saveCard(alice, "4000000000000002");

        pay(alice, card(aliceWallet, "10.00", cardId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("card declined: do not honour"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("0.00");
    }

    @Test
    void cardIsStoredEncryptedAndOnlyItsOwnerCanUseIt() throws Exception {
        long cardId = saveCard(alice, "4242424242424242");
        long mallory = newCustomer();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM saved_cards WHERE id = ?", cardId);
        assertThat(row.values().toString()).doesNotContain("4242424242424242");
        assertThat(row.get("last4")).isEqualTo("4242");
        assertThat(cardVault.reveal(alice, cardId).number()).isEqualTo("4242424242424242");
        assertThatThrownBy(() -> cardVault.reveal(mallory, cardId))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.CARD_NOT_FOUND);

        pay(mallory, card(openWallet(mallory), "1.00", cardId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CARD_NOT_FOUND"));
    }

    @Test
    void invalidCardNumberIsRejected() throws Exception {
        mvc.perform(post("/api/v1/cards")
                        .header(ApiHeaders.USER_ID, alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cardJson("4242424242424241")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CARD"));
    }

    @Test
    void walletPaymentToAMerchant() throws Exception {
        long merchantWallet = openWallet(newCustomer());
        fund(aliceWallet, "100.00");

        pay(alice, walletPayment(aliceWallet, merchantWallet, "60.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.instrument").value("wallet:" + aliceWallet));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("40.00");
        assertThat(balance(merchantWallet)).isEqualByComparingTo("60.00");
    }

    @Test
    void walletPaymentWithoutEnoughMoneyFails() throws Exception {
        long merchantWallet = openWallet(newCustomer());
        fund(aliceWallet, "10.00");

        pay(alice, walletPayment(aliceWallet, merchantWallet, "60.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("Insufficient funds in wallet " + aliceWallet));

        assertThat(balance(aliceWallet)).isEqualByComparingTo("10.00");
        assertThat(balance(merchantWallet)).isEqualByComparingTo("0.00");
        assertLedgerBalanced();
    }

    @Test
    void retriedPaymentIsReplayedNotChargedTwice() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = upi(aliceWallet, "75.00", "alice@okbank");

        String first = pay(alice, body, key)
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "false"))
                .andReturn().getResponse().getContentAsString();
        String retry = pay(alice, body, key)
                .andExpect(status().isCreated())
                .andExpect(header().string(ApiHeaders.IDEMPOTENT_REPLAYED, "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(json.readTree(retry).get("paymentId")).isEqualTo(json.readTree(first).get("paymentId"));
        assertThat(balance(aliceWallet)).isEqualByComparingTo("75.00");
    }

    @Test
    void usdTopUpByUpiIsNotSupported() throws Exception {
        long usdWallet = openWallet(alice, "USD");

        pay(alice, """
                {"method":"UPI","amount":5.00,"currency":"USD","destinationWalletId":%d,"upiId":"alice@okbank"}
                """.formatted(usdWallet))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_CURRENCY"));
    }

    private long saveCard(long customerId, String number) throws Exception {
        String response = mvc.perform(post("/api/v1/cards")
                        .header(ApiHeaders.USER_ID, customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cardJson(number)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("cardId").asLong();
    }

    private ResultActions pay(long userId, String body) throws Exception {
        return pay(userId, body, UUID.randomUUID().toString());
    }

    private ResultActions pay(long userId, String body, String idempotencyKey) throws Exception {
        return mvc.perform(post("/api/v1/payments")
                .header(ApiHeaders.USER_ID, userId)
                .header(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String cardJson(String number) {
        return """
                {"number":"%s","expiryMonth":12,"expiryYear":2030,"holderName":"Alice Test"}
                """.formatted(number);
    }

    private static String upi(long walletId, String amount, String upiId) {
        return """
                {"method":"UPI","amount":%s,"currency":"INR","destinationWalletId":%d,"upiId":"%s"}
                """.formatted(amount, walletId, upiId);
    }

    private static String card(long walletId, String amount, long cardId) {
        return """
                {"method":"CARD","amount":%s,"currency":"INR","destinationWalletId":%d,"cardId":%d,"cvv":"123"}
                """.formatted(amount, walletId, cardId);
    }

    private static String walletPayment(long fromWallet, long toWallet, String amount) {
        return """
                {"method":"WALLET","amount":%s,"currency":"INR","destinationWalletId":%d,"sourceWalletId":%d}
                """.formatted(amount, toWallet, fromWallet);
    }
}
