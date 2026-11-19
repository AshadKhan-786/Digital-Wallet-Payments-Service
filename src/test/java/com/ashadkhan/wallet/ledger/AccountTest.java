package com.ashadkhan.wallet.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import org.junit.jupiter.api.Test;

class AccountTest {

    private final Instant now = Instant.parse("2026-11-19T10:00:00Z");

    @Test
    void creditAndDebitChangeTheBalance() {
        Account wallet = Account.openWallet(1L, "INR", now);

        wallet.credit(new BigDecimal("100.00"), now);
        wallet.debit(new BigDecimal("30.25"), now);

        assertThat(wallet.getBalance()).isEqualByComparingTo("69.75");
    }

    @Test
    void walletCannotBeOverdrawn() {
        Account wallet = Account.openWallet(1L, "INR", now);
        wallet.credit(new BigDecimal("10.00"), now);

        assertThatThrownBy(() -> wallet.debit(new BigDecimal("10.01"), now))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);
        assertThat(wallet.getBalance()).isEqualByComparingTo("10.00");
    }

    @Test
    void systemAccountMayGoNegative() {
        Account upiSettlement = Account.systemAccount("UPI_SETTLEMENT_INR", "INR", now);

        upiSettlement.debit(new BigDecimal("500.00"), now);

        assertThat(upiSettlement.getBalance()).isEqualByComparingTo("-500.00");
    }

    @Test
    void frozenAccountRejectsBothDirections() {
        Account wallet = Account.openWallet(1L, "INR", now);
        wallet.credit(new BigDecimal("50.00"), now);
        wallet.freeze(now);

        assertThatThrownBy(() -> wallet.debit(BigDecimal.ONE, now))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.ACCOUNT_NOT_ACTIVE);
        assertThatThrownBy(() -> wallet.credit(BigDecimal.ONE, now))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.ACCOUNT_NOT_ACTIVE);
    }

    @Test
    void ownershipIsCheckedById() {
        Account wallet = Account.openWallet(7L, "INR", now);

        assertThat(wallet.isOwnedBy(7L)).isTrue();
        assertThat(wallet.isOwnedBy(8L)).isFalse();
        assertThat(Account.systemAccount("X", "INR", now).isOwnedBy(7L)).isFalse();
    }
}
