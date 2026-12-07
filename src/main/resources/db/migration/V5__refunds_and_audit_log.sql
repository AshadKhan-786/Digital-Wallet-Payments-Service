-- Refunds. The payments-ops agent (or an operator) only REQUESTS a refund; nothing moves until a
-- different person approves it. Approval posts a REFUND ledger transaction (reference "RFD:{id}",
-- unique, so a refund is posted at most once) and adds the amount to payments.refunded_amount.
CREATE TABLE refunds (
    id                    BIGINT        NOT NULL AUTO_INCREMENT,
    payment_id            BIGINT        NOT NULL,
    customer_id           BIGINT        NOT NULL,
    wallet_id             BIGINT        NOT NULL,
    amount                DECIMAL(19,2) NOT NULL,
    currency              VARCHAR(3)    NOT NULL,
    status                VARCHAR(20)   NOT NULL,
    reason                VARCHAR(500)  NOT NULL,
    requested_by          VARCHAR(100)  NOT NULL,
    decided_by            VARCHAR(100),
    decision_note         VARCHAR(500),
    ledger_transaction_id BIGINT,
    version               BIGINT        NOT NULL,
    created_at            DATETIME(6)   NOT NULL,
    decided_at            DATETIME(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_refunds_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT fk_refunds_ledger_transaction FOREIGN KEY (ledger_transaction_id) REFERENCES ledger_transactions (id),
    CONSTRAINT ck_refunds_amount_positive CHECK (amount > 0)
);

CREATE INDEX idx_refunds_payment ON refunds (payment_id);
CREATE INDEX idx_refunds_status_created ON refunds (status, created_at);

-- Completed refunds per payment. Updated in the same transaction as the REFUND ledger posting; the
-- check backs up the domain rule that a payment is never refunded for more than was paid.
ALTER TABLE payments ADD COLUMN refunded_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00;
ALTER TABLE payments ADD CONSTRAINT ck_payments_refund_within_amount CHECK (refunded_amount <= amount);

-- Who did what, append-only: every payments-ops agent tool call and every refund request and decision.
CREATE TABLE audit_log (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    actor      VARCHAR(100)  NOT NULL,
    action     VARCHAR(60)   NOT NULL,
    target     VARCHAR(100),
    details    VARCHAR(2000),
    outcome    VARCHAR(10)   NOT NULL,
    created_at DATETIME(6)   NOT NULL,
    PRIMARY KEY (id)
);

CREATE INDEX idx_audit_log_created ON audit_log (created_at);
