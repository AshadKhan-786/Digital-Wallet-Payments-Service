package com.ashadkhan.wallet.payment.gateway;

import java.math.BigDecimal;

import com.ashadkhan.wallet.card.CardDetails;

/** Port to a card payment gateway / acquirer. */
public interface CardGateway {

    Result authorize(CardDetails card, String cvv, BigDecimal amount, String currency, String reference);

    record Result(boolean approved, String authorizationCode, String declineReason) {
    }
}
