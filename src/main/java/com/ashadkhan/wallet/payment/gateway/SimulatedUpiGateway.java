package com.ashadkhan.wallet.payment.gateway;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Component;

/**
 * Sandbox PSP, in the style of payment providers' test modes: the UPI id {@code failure@<bank>} is
 * declined, any other valid UPI id is approved instantly. A real adapter would call the PSP's API.
 */
@Component
public class SimulatedUpiGateway implements UpiGateway {

    @Override
    public Result collect(String vpa, BigDecimal amount, String reference) {
        if (vpa.startsWith("failure@")) {
            return new Result(false, null, "payer declined the collect request");
        }
        long rrn = ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L);
        return new Result(true, String.valueOf(rrn), null);
    }
}
