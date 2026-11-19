package com.ashadkhan.wallet.payment;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Factory pattern: hands out the strategy for a payment method. Spring injects every
 * {@link PaymentStrategy} bean; the factory indexes them by method and fails at startup (not at
 * the first customer request) if a method has no strategy or two.
 */
@Component
public class PaymentStrategyFactory {

    private final Map<PaymentMethod, PaymentStrategy> strategies = new EnumMap<>(PaymentMethod.class);

    public PaymentStrategyFactory(List<PaymentStrategy> all) {
        for (PaymentStrategy strategy : all) {
            PaymentStrategy previous = strategies.put(strategy.method(), strategy);
            if (previous != null) {
                throw new IllegalStateException("Two strategies for " + strategy.method() + ": "
                        + previous.getClass().getSimpleName() + " and " + strategy.getClass().getSimpleName());
            }
        }
        for (PaymentMethod method : PaymentMethod.values()) {
            if (!strategies.containsKey(method)) {
                throw new IllegalStateException("No payment strategy for " + method);
            }
        }
    }

    public PaymentStrategy forMethod(PaymentMethod method) {
        return strategies.get(method);
    }
}
