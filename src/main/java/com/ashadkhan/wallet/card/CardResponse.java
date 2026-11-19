package com.ashadkhan.wallet.card;

import java.time.Instant;

/** What a client may see about a saved card: never the number or expiry. */
public record CardResponse(long cardId, CardBrand brand, String last4, Instant createdAt) {

    static CardResponse from(SavedCard card) {
        return new CardResponse(card.getId(), card.getBrand(), card.getLast4(), card.getCreatedAt());
    }
}
