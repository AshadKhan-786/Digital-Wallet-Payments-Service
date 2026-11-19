-- Transactional outbox. An event row is inserted in the same database transaction as the money
-- movement it describes, so it exists if and only if that change committed. OutboxRelay publishes
-- pending rows afterwards (to SNS in AWS); a broker outage only delays events, it never loses them.
CREATE TABLE outbox_events (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    aggregate_type  VARCHAR(40)   NOT NULL,
    aggregate_id    VARCHAR(64)   NOT NULL,
    event_type      VARCHAR(60)   NOT NULL,
    payload         VARCHAR(4000) NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    attempts        INT           NOT NULL,
    next_attempt_at DATETIME(6)   NOT NULL,
    last_error      VARCHAR(500),
    created_at      DATETIME(6)   NOT NULL,
    published_at    DATETIME(6),
    PRIMARY KEY (id)
);

-- Relay query: WHERE status = 'PENDING' AND next_attempt_at <= now ORDER BY next_attempt_at, id LIMIT 100.
-- The ORDER BY matches the index, so LIMIT 100 reads 100 index entries; ordering by id alone would
-- sort the whole backlog on every batch, and the relay would slow down exactly when it falls behind.
CREATE INDEX idx_outbox_events_status_next ON outbox_events (status, next_attempt_at, id);
