package com.ashadkhan.wallet.card;

import java.time.Instant;
import java.util.Base64;

import com.ashadkhan.wallet.crypto.EncryptedValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A card on file. Everything sensitive is in {@code cardCiphertext}; see EnvelopeEncryptor. */
@Entity
@Table(name = "saved_cards")
public class SavedCard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CardBrand brand;

    @Column(nullable = false, length = 4)
    private String last4;

    /** Base64 of iv || AES-256-GCM(card JSON) || tag, under this card's own data key. */
    @Column(name = "card_ciphertext", nullable = false, length = 1024)
    private String cardCiphertext;

    /** Base64 of the data key, encrypted by the master key. */
    @Column(name = "data_key_ciphertext", nullable = false, length = 512)
    private String dataKeyCiphertext;

    @Column(name = "master_key_id", nullable = false, length = 100)
    private String masterKeyId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SavedCard() {
        // for JPA
    }

    public SavedCard(long customerId, CardBrand brand, String last4, EncryptedValue encrypted, Instant createdAt) {
        this.customerId = customerId;
        this.brand = brand;
        this.last4 = last4;
        this.cardCiphertext = Base64.getEncoder().encodeToString(encrypted.ciphertext());
        this.dataKeyCiphertext = Base64.getEncoder().encodeToString(encrypted.encryptedDataKey());
        this.masterKeyId = encrypted.masterKeyId();
        this.createdAt = createdAt;
    }

    public EncryptedValue encryptedValue() {
        return new EncryptedValue(Base64.getDecoder().decode(cardCiphertext),
                Base64.getDecoder().decode(dataKeyCiphertext), masterKeyId);
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public CardBrand getBrand() {
        return brand;
    }

    public String getLast4() {
        return last4;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
