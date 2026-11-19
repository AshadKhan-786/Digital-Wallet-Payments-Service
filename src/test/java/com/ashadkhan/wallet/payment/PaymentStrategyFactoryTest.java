package com.ashadkhan.wallet.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class PaymentStrategyFactoryTest {

    @Test
    void returnsTheStrategyForEachMethod() {
        PaymentStrategy upi = stub(PaymentMethod.UPI);
        PaymentStrategy card = stub(PaymentMethod.CARD);
        PaymentStrategy wallet = stub(PaymentMethod.WALLET);

        PaymentStrategyFactory factory = new PaymentStrategyFactory(List.of(upi, card, wallet));

        assertThat(factory.forMethod(PaymentMethod.UPI)).isSameAs(upi);
        assertThat(factory.forMethod(PaymentMethod.CARD)).isSameAs(card);
        assertThat(factory.forMethod(PaymentMethod.WALLET)).isSameAs(wallet);
    }

    @Test
    void failsAtStartupWhenAMethodHasNoStrategy() {
        assertThatThrownBy(() -> new PaymentStrategyFactory(List.of(stub(PaymentMethod.UPI), stub(PaymentMethod.CARD))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WALLET");
    }

    @Test
    void failsAtStartupWhenTwoStrategiesClaimOneMethod() {
        assertThatThrownBy(() -> new PaymentStrategyFactory(List.of(
                stub(PaymentMethod.UPI), stub(PaymentMethod.UPI), stub(PaymentMethod.CARD), stub(PaymentMethod.WALLET))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Two strategies for UPI");
    }

    private static PaymentStrategy stub(PaymentMethod method) {
        return new PaymentStrategy() {
            @Override
            public PaymentMethod method() {
                return method;
            }

            @Override
            public String validate(long payerId, PaymentRequest request) {
                return method.name();
            }

            @Override
            public FundingSource authorize(long payerId, PaymentRequest request, String reference) {
                return new FundingSource(1L, method.name(), null);
            }
        };
    }
}
