package com.ashadkhan.wallet.card;

import java.time.Clock;
import java.time.YearMonth;
import java.util.List;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import com.ashadkhan.wallet.crypto.EncryptedValue;
import com.ashadkhan.wallet.crypto.EnvelopeEncryptor;
import com.ashadkhan.wallet.customer.CustomerRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Card vault: stores cards envelope-encrypted and decrypts one only to authorise a payment.
 * The CVV is never stored (card rules forbid it); it travels with each payment request instead.
 */
@Service
public class CardVaultService {

    private final SavedCardRepository cards;
    private final CustomerRepository customers;
    private final EnvelopeEncryptor encryptor;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CardVaultService(SavedCardRepository cards, CustomerRepository customers, EnvelopeEncryptor encryptor,
                            ObjectMapper objectMapper, Clock clock) {
        this.cards = cards;
        this.customers = customers;
        this.encryptor = encryptor;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public CardResponse save(long customerId, SaveCardRequest request) {
        if (!customers.existsById(customerId)) {
            throw new ApiException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer " + customerId + " not found");
        }
        if (!CardNumbers.passesLuhn(request.number())) {
            throw new ApiException(ErrorCode.INVALID_CARD, "Card number is not valid");
        }
        CardDetails card = new CardDetails(request.number(), request.expiryMonth(), request.expiryYear(),
                request.holderName().trim());
        if (card.isExpiredAt(YearMonth.now(clock))) {
            throw new ApiException(ErrorCode.CARD_EXPIRED, "Card has expired");
        }
        EncryptedValue encrypted = encryptor.encrypt(toJson(card), encryptionContext(customerId));
        SavedCard saved = cards.save(new SavedCard(customerId, card.brand(), card.last4(), encrypted, clock.instant()));
        return CardResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<CardResponse> list(long customerId) {
        return cards.findByCustomerIdOrderByIdAsc(customerId).stream().map(CardResponse::from).toList();
    }

    /** Brand and last four digits of one of the customer's cards, without decrypting anything. */
    @Transactional
    public CardResponse describe(long customerId, long cardId) {
        return CardResponse.from(requireOwned(customerId, cardId));
    }

    /**
     * Decrypts a saved card for authorisation: the only place a card number exists in plaintext.
     * Reads the primary database (not a replica), so a card saved a moment ago is always found.
     */
    @Transactional
    public CardDetails reveal(long customerId, long cardId) {
        SavedCard card = requireOwned(customerId, cardId);
        return fromJson(encryptor.decrypt(card.encryptedValue(), encryptionContext(customerId)));
    }

    /** Another customer's card is reported as "not found", so card ids cannot be probed. */
    private SavedCard requireOwned(long customerId, long cardId) {
        return cards.findById(cardId)
                .filter(saved -> saved.getCustomerId() == customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.CARD_NOT_FOUND, "Card " + cardId + " not found"));
    }

    /**
     * Bound to the ciphertext as associated data (KMS: "encryption context"): a card's ciphertext
     * copied into another customer's row cannot be decrypted there.
     */
    static String encryptionContext(long customerId) {
        return "saved-card:customer:" + customerId;
    }

    private String toJson(CardDetails card) {
        try {
            return objectMapper.writeValueAsString(card);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize card", e);
        }
    }

    private CardDetails fromJson(String json) {
        try {
            return objectMapper.readValue(json, CardDetails.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot read decrypted card", e);
        }
    }
}
