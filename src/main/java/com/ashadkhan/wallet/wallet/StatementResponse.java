package com.ashadkhan.wallet.wallet;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.ashadkhan.wallet.ledger.EntryDirection;
import com.ashadkhan.wallet.ledger.LedgerEntry;
import com.ashadkhan.wallet.ledger.TransactionType;

/** One page of a wallet statement, newest entry first. */
public record StatementResponse(long walletId,
                                String currency,
                                Instant from,
                                Instant to,
                                int page,
                                int size,
                                boolean hasNext,
                                List<Line> entries) {

    public record Line(long entryId,
                       long transactionId,
                       TransactionType type,
                       EntryDirection direction,
                       BigDecimal amount,
                       BigDecimal balanceAfter,
                       String description,
                       Instant createdAt) {

        static Line from(LedgerEntry entry) {
            return new Line(entry.getId(), entry.getTransaction().getId(), entry.getTransaction().getType(),
                    entry.getDirection(), entry.getAmount(), entry.getBalanceAfter(),
                    entry.getTransaction().getDescription(), entry.getCreatedAt());
        }
    }
}
