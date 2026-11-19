package com.ashadkhan.wallet.transfer;

import java.math.BigDecimal;
import java.time.Instant;

import com.ashadkhan.wallet.ledger.LedgerTransaction;

/** A completed transfer. Transfers post synchronously, so there is no pending state. */
public record TransferResponse(long transferId,
                               long fromWalletId,
                               long toWalletId,
                               BigDecimal amount,
                               String currency,
                               String status,
                               String note,
                               Instant createdAt) {

    static TransferResponse from(LedgerTransaction transaction) {
        return new TransferResponse(transaction.getId(),
                transaction.debitEntry().getAccountId(),
                transaction.creditEntry().getAccountId(),
                transaction.getAmount(),
                transaction.getCurrency(),
                "COMPLETED",
                transaction.getDescription(),
                transaction.getCreatedAt());
    }
}
