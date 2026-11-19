package com.ashadkhan.wallet.card;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CardNumbersTest {

    @ParameterizedTest
    @ValueSource(strings = {"4242424242424242", "4000000000000002", "5555555555554444", "378282246310005", "6522940000000003"})
    void acceptsNumbersThatPassLuhn(String number) {
        assertThat(CardNumbers.passesLuhn(number)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"4242424242424241", "1234567890123456", "42424242", "4242a24242424242"})
    void rejectsTyposAndGarbage(String number) {
        assertThat(CardNumbers.passesLuhn(number)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "4242424242424242, VISA",
            "5555555555554444, MASTERCARD",
            "2223003122003222, MASTERCARD",
            "378282246310005, AMEX",
            "6522940000000003, RUPAY",
            "9999999999999995, OTHER"
    })
    void detectsTheBrand(String number, CardBrand brand) {
        assertThat(CardBrand.detect(number)).isEqualTo(brand);
    }

    @Test
    void cardIsValidUntilTheEndOfItsExpiryMonth() {
        CardDetails card = new CardDetails("4242424242424242", 11, 2026, "A");

        assertThat(card.isExpiredAt(YearMonth.of(2026, 11))).isFalse();
        assertThat(card.isExpiredAt(YearMonth.of(2026, 12))).isTrue();
    }

    @Test
    void toStringNeverContainsTheCardNumber() {
        CardDetails card = new CardDetails("4242424242424242", 12, 2030, "A Holder");

        assertThat(card.toString()).doesNotContain("4242424242424242").contains("****4242");
        assertThat(new SaveCardRequest("4242424242424242", 12, 2030, "A").toString()).doesNotContain("4242");
    }
}
