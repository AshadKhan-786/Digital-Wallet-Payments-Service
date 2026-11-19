package com.ashadkhan.wallet.wallet;

import java.math.BigDecimal;
import java.time.Instant;

import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountStatus;

public record WalletResponse(long walletId,
                             long customerId,
                             String currency,
                             BigDecimal balance,
                             AccountStatus status,
                             Instant updatedAt) {

    static WalletResponse from(Account account) {
        return new WalletResponse(account.getId(), account.getCustomerId(), account.getCurrency(),
                account.getBalance(), account.getStatus(), account.getUpdatedAt());
    }
}
