package com.ashadkhan.wallet.alert;

import static com.ashadkhan.wallet.alert.Messages.completedRefund;
import static com.ashadkhan.wallet.alert.Messages.event;
import static com.ashadkhan.wallet.alert.Messages.failedPayment;
import static com.ashadkhan.wallet.alert.Messages.succeededPayment;
import static com.ashadkhan.wallet.alert.Messages.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ReceiptRulesTest {

    private final ReceiptRules receipts = new ReceiptRules();

    @Test
    void aTransferSendsAReceiptToTheSenderAndANoticeToTheRecipient() {
        assertThat(receipts.decide(event("17", "TRANSFER_COMPLETED", transfer("120.50", "379.50", "INR"))))
                .containsExactly(
                        new Alert(AlertType.TRANSFER_RECEIPT, "17", 42,
                                "Receipt: you sent INR 120.50 from wallet 7 to wallet 9 (transfer 1234). Balance: INR 379.50."),
                        new Alert(AlertType.MONEY_RECEIVED, "17", 43,
                                "You received INR 120.50 in wallet 9 from wallet 7 (transfer 1234)."));
    }

    @Test
    void aSucceededPaymentSendsThePayerAReceipt() {
        assertThat(receipts.decide(event("21", "PAYMENT_SUCCEEDED", succeededPayment())))
                .containsExactly(new Alert(AlertType.PAYMENT_RECEIPT, "21", 42,
                        "Receipt: INR 250.00 paid into wallet 7 by upi:a***@okbank (payment 89)."));
    }

    @Test
    void aCompletedRefundSendsTheCustomerAReceipt() {
        assertThat(receipts.decide(event("31", "REFUND_COMPLETED", completedRefund())))
                .containsExactly(new Alert(AlertType.REFUND_RECEIPT, "31", 42,
                        "Your refund of INR 100.00 for payment 89 is complete (refund 3)."));
    }

    @Test
    void aFailedPaymentGetsNoReceipt() {
        assertThat(receipts.decide(event("22", "PAYMENT_FAILED", failedPayment("\"482913\"")))).isEmpty();
        assertThat(receipts.decide(event("23", "SOMETHING_NEW", "{}"))).isEmpty();
    }

    @Test
    void aMalformedEventIsRejected() {
        assertThatThrownBy(() -> receipts.decide(event("24", "PAYMENT_SUCCEEDED", "{\"paymentId\":89}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
    }
}
