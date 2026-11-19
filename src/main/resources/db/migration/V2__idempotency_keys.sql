-- Idempotency-Key records for the JPA store. The planned DynamoDB adapter uses a table with the
-- same attributes and a native TTL on expires_at instead of the scheduled purge.
CREATE TABLE idempotency_keys (
    idempotency_key VARCHAR(200)  NOT NULL,
    request_hash    VARCHAR(64)   NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    response_body   VARCHAR(4000),
    locked_until    DATETIME(6)   NOT NULL,
    expires_at      DATETIME(6)   NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    PRIMARY KEY (idempotency_key)
);

CREATE INDEX idx_idempotency_keys_expires ON idempotency_keys (expires_at);
