package com.ashadkhan.wallet.payment.gateway;

import java.math.BigDecimal;

/** Port to a UPI payment service provider (PSP). */
public interface UpiGateway {

    /**
     * Sends a collect request: the payer's bank debits their account (in real life after the payer
     * approves it in their UPI app).
     */
    Result collect(String vpa, BigDecimal amount, String reference);

    /** @param rrn the network's retrieval reference number when approved */
    record Result(boolean approved, String rrn, String declineReason) {
    }
}
