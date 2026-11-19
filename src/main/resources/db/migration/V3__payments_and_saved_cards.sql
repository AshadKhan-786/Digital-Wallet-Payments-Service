-- Card vault. The card number, expiry and holder name are envelope-encrypted: AES-256-GCM under a
-- random per-card data key, and that data key is itself encrypted by the master key (AWS KMS in
-- production). Only the brand and the last four digits are stored in clear, for display.
CREATE TABLE saved_cards (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id         BIGINT        NOT NULL,
    brand               VARCHAR(20)   NOT NULL,
    last4               VARCHAR(4)    NOT NULL,
    card_ciphertext     VARCHAR(1024) NOT NULL,
    data_key_ciphertext VARCHAR(512)  NOT NULL,
    master_key_id       VARCHAR(100)  NOT NULL,
    created_at          DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_saved_cards_customer FOREIGN KEY (customer_id) REFERENCES customers (id)
);

CREATE INDEX idx_saved_cards_customer ON saved_cards (customer_id);

-- Money coming into a wallet (a top-up or a merchant payment) by UPI, card or another wallet.
-- PENDING while the external network is asked; SUCCEEDED once posted to the ledger; FAILED otherwise.
-- The unique reference (payer + Idempotency-Key) means a payment request is only ever created once.
CREATE TABLE payments (
    id                    BIGINT        NOT NULL AUTO_INCREMENT,
    reference             VARCHAR(120)  NOT NULL,
    customer_id           BIGINT        NOT NULL,
    method                VARCHAR(10)   NOT NULL,
    status                VARCHAR(20)   NOT NULL,
    amount                DECIMAL(19,2) NOT NULL,
    currency              VARCHAR(3)    NOT NULL,
    destination_wallet_id BIGINT        NOT NULL,
    source_account_id     BIGINT,
    instrument            VARCHAR(100),
    gateway_reference     VARCHAR(100),
    failure_reason        VARCHAR(255),
    ledger_transaction_id BIGINT,
    version               BIGINT        NOT NULL,
    created_at            DATETIME(6)   NOT NULL,
    updated_at            DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payments_reference UNIQUE (reference),
    CONSTRAINT fk_payments_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_payments_destination FOREIGN KEY (destination_wallet_id) REFERENCES accounts (id),
    CONSTRAINT fk_payments_source FOREIGN KEY (source_account_id) REFERENCES accounts (id),
    CONSTRAINT fk_payments_ledger_transaction FOREIGN KEY (ledger_transaction_id) REFERENCES ledger_transactions (id)
);

CREATE INDEX idx_payments_customer_created ON payments (customer_id, created_at);
