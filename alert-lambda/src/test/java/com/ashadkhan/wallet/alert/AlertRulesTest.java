package com.ashadkhan.wallet.alert;

import static com.ashadkhan.wallet.alert.Messages.event;
import static com.ashadkhan.wallet.alert.Messages.failedPayment;
import static com.ashadkhan.wallet.alert.Messages.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class AlertRulesTest {

    private final AlertRules rules = new AlertRules(
            Map.of("INR", new BigDecimal("50000"), "USD", new BigDecimal("1000")),
            Map.of("INR", new BigDecimal("500"), "USD", new BigDecimal("10")));

    @Test
    void aTransferAtTheLargeThresholdAlertsTheSender() {
        List<Alert> alerts = rules.decide(event("17", "TRANSFER_COMPLETED", transfer("50000.00", "25000.00", "INR")));

        assertThat(alerts).containsExactly(new Alert(AlertType.LARGE_TRANSFER, "17", 42,
                "INR 50000.00 was sent from wallet 7"));
    }

    @Test
    void aTransferBelowTheThresholdDoesNot() {
        assertThat(rules.decide(event("17", "TRANSFER_COMPLETED", transfer("49999.99", "25000.00", "INR")))).isEmpty();
    }

    @Test
    void thresholdsArePerCurrency() {
        assertThat(rules.decide(event("17", "TRANSFER_COMPLETED", transfer("1000.00", "5000.00", "USD"))))
                .extracting(Alert::type).containsExactly(AlertType.LARGE_TRANSFER);
        assertThat(rules.decide(event("18", "TRANSFER_COMPLETED", transfer("1000.00", "5000.00", "INR")))).isEmpty();
        assertThat(rules.decide(event("19", "TRANSFER_COMPLETED", transfer("90000.00", "1.00", "EUR"))))
                .as("no thresholds for EUR").isEmpty();
    }

    @Test
    void lowBalanceAlertsOnTheTransferThatCrossesTheThreshold() {
        List<Alert> alerts = rules.decide(event("17", "TRANSFER_COMPLETED", transfer("20.00", "499.99", "INR")));

        assertThat(alerts).containsExactly(new Alert(AlertType.LOW_BALANCE, "17", 42,
                "Wallet 7 balance is down to INR 499.99"));
    }

    @Test
    void lowBalanceIsNotRepeatedWhileTheBalanceStaysLow() {
        // 400.00 before, 300.00 after: already below 500 before this transfer
        assertThat(rules.decide(event("17", "TRANSFER_COMPLETED", transfer("100.00", "300.00", "INR")))).isEmpty();
        // exactly at the threshold is not below it
        assertThat(rules.decide(event("18", "TRANSFER_COMPLETED", transfer("10.00", "500.00", "INR")))).isEmpty();
    }

    @Test
    void oneTransferCanRaiseBoth() {
        assertThat(rules.decide(event("17", "TRANSFER_COMPLETED", transfer("60000.00", "100.00", "INR"))))
                .extracting(Alert::type).containsExactly(AlertType.LARGE_TRANSFER, AlertType.LOW_BALANCE);
    }

    @Test
    void amountsKeepEveryDigit() {
        // The ledger's DECIMAL(19,2) holds 17 integer digits; a double keeps about 16 significant digits
        // and would turn this amount into 12345678901234568.
        WalletEvent event = event("17", "TRANSFER_COMPLETED", transfer("12345678901234567.89", "0.00", "INR"));

        assertThat(event.payload().get("amount").decimalValue()).isEqualByComparingTo("12345678901234567.89");
    }

    @Test
    void aFailedPaymentWithAGatewayReferenceNeedsAReversal() {
        List<Alert> alerts = rules.decide(event("21", "PAYMENT_FAILED", failedPayment("\"482913\"")));

        assertThat(alerts).singleElement().satisfies(alert -> {
            assertThat(alert.type()).isEqualTo(AlertType.REVERSAL_NEEDED);
            assertThat(alert.customerId()).isEqualTo(42);
            assertThat(alert.message()).isEqualTo("Payment 88: CARD authorised INR 99.99 (reference 482913) but it "
                    + "was not posted (Wallet 7 is not active). Reverse the authorisation.");
        });
    }

    @Test
    void aDeclinedPaymentNeedsNothing() {
        assertThat(rules.decide(event("21", "PAYMENT_FAILED", failedPayment("null")))).isEmpty();
    }

    @Test
    void otherEventTypesRaiseNothing() {
        assertThat(rules.decide(event("22", "PAYMENT_SUCCEEDED", "{\"paymentId\":89}"))).isEmpty();
        assertThat(rules.decide(event("23", "SOMETHING_NEW", "{}"))).isEmpty();
    }

    @Test
    void aMalformedEventIsRejected() {
        assertThatThrownBy(() -> rules.decide(event("17", "TRANSFER_COMPLETED", "{\"currency\":\"INR\"}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void thresholdsComeFromTheEnvironmentWithDefaults() {
        AlertRules configured = AlertRules.fromEnvironment(Map.of("LARGE_TRANSFER_THRESHOLDS", "INR=100, USD=5"));

        assertThat(configured.decide(event("17", "TRANSFER_COMPLETED", transfer("100.00", "20000.00", "INR"))))
                .extracting(Alert::type).containsExactly(AlertType.LARGE_TRANSFER);
        assertThat(configured.decide(event("18", "TRANSFER_COMPLETED", transfer("1.00", "499.00", "INR"))))
                .as("default low-balance threshold INR 500").extracting(Alert::type).containsExactly(AlertType.LOW_BALANCE);
        assertThatThrownBy(() -> AlertRules.thresholds("INR:100")).isInstanceOf(IllegalArgumentException.class);
    }
}
