-- Customers own wallets.
CREATE TABLE customers (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    full_name  VARCHAR(120) NOT NULL,
    email      VARCHAR(255) NOT NULL,
    phone      VARCHAR(20),
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_customers_email UNIQUE (email)
);

-- Ledger accounts. A WALLET belongs to a customer and can never go below zero (enforced in the
-- domain model and again by ck_accounts_wallet_not_negative). A SYSTEM account mirrors money that
-- lives outside the ledger, e.g. funds arriving through the UPI network, so it may go negative.
CREATE TABLE accounts (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id BIGINT,
    type        VARCHAR(20)   NOT NULL,
    code        VARCHAR(40),
    currency    VARCHAR(3)    NOT NULL,
    balance     DECIMAL(19,2) NOT NULL,
    status      VARCHAR(20)   NOT NULL,
    version     BIGINT        NOT NULL,
    created_at  DATETIME(6)   NOT NULL,
    updated_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_accounts_code UNIQUE (code),
    CONSTRAINT uk_accounts_customer_currency_type UNIQUE (customer_id, currency, type),
    CONSTRAINT fk_accounts_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT ck_accounts_wallet_not_negative CHECK (type <> 'WALLET' OR balance >= 0)
);

-- One row per business event that moved money (a transfer or a payment). The unique reference
-- makes posting exactly-once: the same request can never be written to the ledger twice.
CREATE TABLE ledger_transactions (
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    type        VARCHAR(20)   NOT NULL,
    reference   VARCHAR(120)  NOT NULL,
    amount      DECIMAL(19,2) NOT NULL,
    currency    VARCHAR(3)    NOT NULL,
    description VARCHAR(255),
    created_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_ledger_transactions_reference UNIQUE (reference)
);

-- Double-entry lines: each transaction has a DEBIT and a CREDIT of the same amount, so the sum of
-- all credits minus all debits is always zero. balance_after gives statements a running balance.
CREATE TABLE ledger_entries (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    transaction_id BIGINT        NOT NULL,
    account_id     BIGINT        NOT NULL,
    direction      VARCHAR(6)    NOT NULL,
    amount         DECIMAL(19,2) NOT NULL,
    balance_after  DECIMAL(19,2) NOT NULL,
    created_at     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_ledger_entries_transaction FOREIGN KEY (transaction_id) REFERENCES ledger_transactions (id),
    CONSTRAINT fk_ledger_entries_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT ck_ledger_entries_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_ledger_entries_direction CHECK (direction IN ('DEBIT', 'CREDIT'))
);

-- Statement query: WHERE account_id = ? AND created_at >= ? AND created_at < ? ORDER BY created_at DESC
CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (account_id, created_at);
CREATE INDEX idx_ledger_entries_transaction ON ledger_entries (transaction_id);

-- Settlement accounts: the source side of top-ups and payments that arrive through UPI or cards.
INSERT INTO accounts (customer_id, type, code, currency, balance, status, version, created_at, updated_at) VALUES
    (NULL, 'SYSTEM', 'UPI_SETTLEMENT_INR',  'INR', 0.00, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'SYSTEM', 'CARD_SETTLEMENT_INR', 'INR', 0.00, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    (NULL, 'SYSTEM', 'CARD_SETTLEMENT_USD', 'USD', 0.00, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
