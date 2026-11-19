package com.ashadkhan.wallet.payment.gateway;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;

import com.ashadkhan.wallet.card.CardDetails;
import org.springframework.stereotype.Component;

/**
 * Sandbox card gateway: test card 4000 0000 0000 0002 is always declined (the usual "generic
 * decline" test number); every other valid card is approved with a random authorisation code.
 */
@Component
public class SimulatedCardGateway implements CardGateway {

    public static final String DECLINED_TEST_CARD = "4000000000000002";

    @Override
    public Result authorize(CardDetails card, String cvv, BigDecimal amount, String currency, String reference) {
        if (DECLINED_TEST_CARD.equals(card.number())) {
            return new Result(false, null, "do not honour");
        }
        String authorizationCode = Integer.toString(ThreadLocalRandom.current().nextInt(100_000, 1_000_000));
        return new Result(true, authorizationCode, null);
    }
}
