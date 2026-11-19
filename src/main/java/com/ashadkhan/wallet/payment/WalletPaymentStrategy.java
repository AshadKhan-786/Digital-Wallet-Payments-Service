package com.ashadkhan.wallet.payment;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.ledger.AccountRepository;
import org.springframework.stereotype.Component;

/** Pays from one of the payer's own wallets: no external network, the ledger does everything. */
@Component
public class WalletPaymentStrategy implements PaymentStrategy {

    private final AccountRepository accounts;

    public WalletPaymentStrategy(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public PaymentMethod method() {
        return PaymentMethod.WALLET;
    }

    @Override
    public String validate(long payerId, PaymentRequest request) {
        Long sourceWalletId = request.sourceWalletId();
        if (sourceWalletId == null) {
            throw new ApiException(ErrorCode.INVALID_PAYMENT_DETAILS, "sourceWalletId is required for WALLET payments");
        }
        if (sourceWalletId.equals(request.destinationWalletId())) {
            throw new ApiException(ErrorCode.SAME_WALLET, "Source and destination wallet must differ");
        }
        accounts.findById(sourceWalletId)
                .filter(account -> account.isWallet() && account.isOwnedBy(payerId))
                .orElseThrow(() -> new ApiException(ErrorCode.WALLET_NOT_FOUND, "Wallet " + sourceWalletId + " not found"));
        return "wallet:" + sourceWalletId;
    }

    @Override
    public FundingSource authorize(long payerId, PaymentRequest request, String reference) {
        // Nothing to authorise externally. The balance is not checked here (that would race with
        // other payments); the ledger checks it atomically when it posts.
        return new FundingSource(request.sourceWalletId(), "wallet:" + request.sourceWalletId(), null);
    }
}
