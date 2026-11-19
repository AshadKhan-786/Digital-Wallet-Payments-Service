package com.ashadkhan.wallet.payment;

import java.util.regex.Pattern;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.payment.gateway.UpiGateway;
import org.springframework.stereotype.Component;

/** Pulls money from the payer's bank account over UPI; it lands in the UPI settlement account. */
@Component
public class UpiPaymentStrategy implements PaymentStrategy {

    /** Virtual payment address: handle@psp, e.g. alice@okbank. */
    private static final Pattern VPA = Pattern.compile("[a-zA-Z0-9._-]{2,256}@[a-zA-Z]{2,64}");

    private final UpiGateway gateway;
    private final SettlementAccounts settlementAccounts;

    public UpiPaymentStrategy(UpiGateway gateway, SettlementAccounts settlementAccounts) {
        this.gateway = gateway;
        this.settlementAccounts = settlementAccounts;
    }

    @Override
    public PaymentMethod method() {
        return PaymentMethod.UPI;
    }

    @Override
    public String validate(long payerId, PaymentRequest request) {
        String vpa = request.upiId();
        if (vpa == null || !VPA.matcher(vpa).matches()) {
            throw new ApiException(ErrorCode.INVALID_PAYMENT_DETAILS, "upiId must be a UPI id such as name@bank");
        }
        settlementAccounts.upi(request.currency()); // UPI is INR-only: UNSUPPORTED_CURRENCY otherwise
        return "upi:" + mask(vpa);
    }

    @Override
    public FundingSource authorize(long payerId, PaymentRequest request, String reference) {
        UpiGateway.Result result = gateway.collect(request.upiId(), request.amount(), reference);
        if (!result.approved()) {
            throw new PaymentDeclinedException("UPI collect declined: " + result.declineReason());
        }
        return new FundingSource(settlementAccounts.upi(request.currency()), "upi:" + mask(request.upiId()), result.rrn());
    }

    /** alice@okbank -> a***@okbank */
    static String mask(String vpa) {
        int at = vpa.indexOf('@');
        return vpa.charAt(0) + "***" + vpa.substring(at);
    }
}
