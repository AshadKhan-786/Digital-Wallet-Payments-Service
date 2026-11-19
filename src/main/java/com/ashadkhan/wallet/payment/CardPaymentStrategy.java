package com.ashadkhan.wallet.payment;

import java.time.Clock;
import java.time.YearMonth;

import com.ashadkhan.wallet.card.CardDetails;
import com.ashadkhan.wallet.card.CardResponse;
import com.ashadkhan.wallet.card.CardVaultService;
import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.payment.gateway.CardGateway;
import org.springframework.stereotype.Component;

/** Charges a card from the vault; the money lands in the card settlement account. */
@Component
public class CardPaymentStrategy implements PaymentStrategy {

    private final CardVaultService vault;
    private final CardGateway gateway;
    private final SettlementAccounts settlementAccounts;
    private final Clock clock;

    public CardPaymentStrategy(CardVaultService vault, CardGateway gateway, SettlementAccounts settlementAccounts,
                               Clock clock) {
        this.vault = vault;
        this.gateway = gateway;
        this.settlementAccounts = settlementAccounts;
        this.clock = clock;
    }

    @Override
    public PaymentMethod method() {
        return PaymentMethod.CARD;
    }

    @Override
    public String validate(long payerId, PaymentRequest request) {
        if (request.cardId() == null || request.cvv() == null) {
            throw new ApiException(ErrorCode.INVALID_PAYMENT_DETAILS, "cardId and cvv are required for CARD payments");
        }
        settlementAccounts.card(request.currency());
        CardResponse card = vault.describe(payerId, request.cardId()); // ownership check, no decryption
        return "card:" + card.brand() + " ****" + card.last4();
    }

    @Override
    public FundingSource authorize(long payerId, PaymentRequest request, String reference) {
        CardDetails card = vault.reveal(payerId, request.cardId()); // decrypted only for this call
        if (card.isExpiredAt(YearMonth.now(clock))) {
            throw new PaymentDeclinedException("card expired");
        }
        CardGateway.Result result = gateway.authorize(card, request.cvv(), request.amount(), request.currency(), reference);
        if (!result.approved()) {
            throw new PaymentDeclinedException("card declined: " + result.declineReason());
        }
        return new FundingSource(settlementAccounts.card(request.currency()),
                "card:" + card.brand() + " ****" + card.last4(), result.authorizationCode());
    }
}
