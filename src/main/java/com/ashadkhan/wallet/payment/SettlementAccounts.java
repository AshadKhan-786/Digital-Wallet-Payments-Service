package com.ashadkhan.wallet.payment;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.ledger.Account;
import com.ashadkhan.wallet.ledger.AccountRepository;
import org.springframework.stereotype.Component;

/**
 * Finds the SYSTEM account that mirrors money arriving from an external network, by code
 * (UPI_SETTLEMENT_INR, CARD_SETTLEMENT_USD, ...). Ids never change, so they are cached.
 */
@Component
public class SettlementAccounts {

    private final AccountRepository accounts;
    private final Map<String, Long> idsByCode = new ConcurrentHashMap<>();

    public SettlementAccounts(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public long upi(String currency) {
        return lookup("UPI_SETTLEMENT_" + currency, "UPI", currency);
    }

    public long card(String currency) {
        return lookup("CARD_SETTLEMENT_" + currency, "Card", currency);
    }

    private long lookup(String code, String network, String currency) {
        Long id = idsByCode.computeIfAbsent(code, c -> accounts.findByCode(c).map(Account::getId).orElse(null));
        if (id == null) {
            throw new ApiException(ErrorCode.UNSUPPORTED_CURRENCY, network + " payments are not available in " + currency);
        }
        return id;
    }
}
