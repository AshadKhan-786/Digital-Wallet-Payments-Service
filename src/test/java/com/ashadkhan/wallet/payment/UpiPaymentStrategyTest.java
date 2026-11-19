package com.ashadkhan.wallet.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.payment.gateway.UpiGateway;
import org.junit.jupiter.api.Test;

class UpiPaymentStrategyTest {

    private static final long UPI_SETTLEMENT = 1L;

    private final UpiGateway gateway = mock(UpiGateway.class);
    private final SettlementAccounts settlementAccounts = mock(SettlementAccounts.class);
    private final UpiPaymentStrategy strategy = new UpiPaymentStrategy(gateway, settlementAccounts);

    @Test
    void approvedCollectIsFundedFromTheUpiSettlementAccount() {
        when(settlementAccounts.upi("INR")).thenReturn(UPI_SETTLEMENT);
        when(gateway.collect(eq("alice@okbank"), any(), anyString())).thenReturn(new UpiGateway.Result(true, "123456789012", null));

        assertThat(strategy.validate(7L, request("alice@okbank"))).isEqualTo("upi:a***@okbank");
        FundingSource source = strategy.authorize(7L, request("alice@okbank"), "PAY:7:k1");

        assertThat(source.accountId()).isEqualTo(UPI_SETTLEMENT);
        assertThat(source.gatewayReference()).isEqualTo("123456789012");
        assertThat(source.instrument()).isEqualTo("upi:a***@okbank");
    }

    @Test
    void declinedCollectThrowsDeclined() {
        when(settlementAccounts.upi("INR")).thenReturn(UPI_SETTLEMENT);
        when(gateway.collect(anyString(), any(), anyString())).thenReturn(new UpiGateway.Result(false, null, "limit exceeded"));

        assertThatThrownBy(() -> strategy.authorize(7L, request("bob@okbank"), "PAY:7:k2"))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("limit exceeded");
    }

    @Test
    void malformedUpiIdIsRejectedBeforeCallingTheNetwork() {
        assertThatThrownBy(() -> strategy.validate(7L, request("not-a-upi-id")))
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.INVALID_PAYMENT_DETAILS);
        verifyNoInteractions(gateway);
    }

    private static PaymentRequest request(String upiId) {
        return new PaymentRequest(PaymentMethod.UPI, new BigDecimal("100.00"), "INR", 10L, null, upiId, null, null, null);
    }
}
