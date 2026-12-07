package com.ashadkhan.wallet.opsagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.ashadkhan.wallet.opsagent.OpsViews.DuplicateGroup;
import com.ashadkhan.wallet.payment.Payment;
import com.ashadkhan.wallet.payment.PaymentMethod;
import com.ashadkhan.wallet.payment.PaymentStatus;
import org.junit.jupiter.api.Test;

class DuplicatePaymentDetectorTest {

    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(10);

    @Test
    void theSamePaymentSecondsApartIsAPossibleDuplicate() {
        List<DuplicateGroup> groups = DuplicatePaymentDetector.find(List.of(
                payment(1, "99.00", 0), payment(2, "99.0", 6), payment(3, "50.00", 8)), WINDOW);

        assertThat(groups).singleElement().satisfies(group -> {
            assertThat(group.paymentIds()).containsExactly(1L, 2L);
            assertThat(group.explanation()).startsWith("2 payments of INR 99.00 into wallet 7 by upi:a***@okbank "
                    + "within 6 seconds");
        });
    }

    @Test
    void paymentsFurtherApartThanTheWindowAreNot() {
        assertThat(DuplicatePaymentDetector.find(List.of(payment(1, "99.00", 0), payment(2, "99.00", 601)), WINDOW))
                .isEmpty();
    }

    @Test
    void aChainOfRepeatsIsOneGroupAndALaterRepeatStartsAnother() {
        List<DuplicateGroup> groups = DuplicatePaymentDetector.find(List.of(
                payment(4, "10.00", 1500), payment(1, "10.00", 0), payment(2, "10.00", 300), payment(3, "10.00", 590),
                payment(5, "10.00", 1520)), WINDOW);

        assertThat(groups).extracting(DuplicateGroup::paymentIds)
                .containsExactly(List.of(1L, 2L, 3L), List.of(4L, 5L));
    }

    @Test
    void failedPaymentsAndDifferentInstrumentsOrWalletsDoNotCount() {
        Payment failed = payment(2, "99.00", 5);
        when(failed.getStatus()).thenReturn(PaymentStatus.FAILED);
        Payment otherCard = payment(3, "99.00", 6);
        when(otherCard.getInstrument()).thenReturn("card:VISA ****4242");
        Payment otherWallet = payment(4, "99.00", 7);
        when(otherWallet.getDestinationWalletId()).thenReturn(8L);

        assertThat(DuplicatePaymentDetector.find(List.of(payment(1, "99.00", 0), failed, otherCard, otherWallet),
                WINDOW)).isEmpty();
    }

    private static Payment payment(long id, String amount, long secondsAfterT0) {
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(id);
        when(payment.getStatus()).thenReturn(PaymentStatus.SUCCEEDED);
        when(payment.getMethod()).thenReturn(PaymentMethod.UPI);
        when(payment.getInstrument()).thenReturn("upi:a***@okbank");
        when(payment.getDestinationWalletId()).thenReturn(7L);
        when(payment.getAmount()).thenReturn(new BigDecimal(amount));
        when(payment.getCurrency()).thenReturn("INR");
        when(payment.getCreatedAt()).thenReturn(T0.plusSeconds(secondsAfterT0));
        return payment;
    }
}
