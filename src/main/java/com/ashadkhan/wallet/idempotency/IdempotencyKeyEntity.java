package com.ashadkhan.wallet.idempotency;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKeyEntity implements Persistable<String> {

    @Id
    @Column(name = "idempotency_key", length = 200)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IdempotencyStatus status;

    @Column(name = "response_body", length = 4000)
    private String responseBody;

    @Column(name = "locked_until", nullable = false)
    private Instant lockedUntil;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * The id is assigned by us, not generated, so Spring Data cannot tell a new record from an
     * existing one. Without this flag save() would merge (SELECT, then UPDATE an existing row) instead
     * of persist (plain INSERT, which fails on a duplicate key — exactly the behaviour we need).
     */
    @Transient
    private boolean newRecord;

    protected IdempotencyKeyEntity() {
        // for JPA
    }

    static IdempotencyKeyEntity newRecord(IdempotencyRecord record, Instant now) {
        IdempotencyKeyEntity entity = new IdempotencyKeyEntity();
        entity.idempotencyKey = record.key();
        entity.requestHash = record.requestHash();
        entity.status = record.status();
        entity.responseBody = record.responseBody();
        entity.lockedUntil = record.lockedUntil();
        entity.expiresAt = record.expiresAt();
        entity.createdAt = now;
        entity.newRecord = true;
        return entity;
    }

    IdempotencyRecord toRecord() {
        return new IdempotencyRecord(idempotencyKey, requestHash, status, responseBody, lockedUntil, expiresAt);
    }

    @Override
    public String getId() {
        return idempotencyKey;
    }

    @Override
    public boolean isNew() {
        return newRecord;
    }
}
