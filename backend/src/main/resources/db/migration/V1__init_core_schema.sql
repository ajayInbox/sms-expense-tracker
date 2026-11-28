-- V1__init_core_schema.sql

CREATE TABLE users (
    id              UUID PRIMARY KEY,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    full_name       VARCHAR(120) NOT NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE refresh_tokens (
    id              UUID PRIMARY KEY,
    user_id         UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash      VARCHAR(64)  NOT NULL UNIQUE,
    expires_at      TIMESTAMPTZ  NOT NULL,
    revoked         BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);

CREATE TABLE categories (
    id              VARCHAR(64)  PRIMARY KEY,
    user_id         UUID         REFERENCES users(id) ON DELETE CASCADE,
    name            VARCHAR(80)  NOT NULL,
    icon_key        VARCHAR(40)  NOT NULL,
    color_hex       VARCHAR(16)  NOT NULL,
    is_system       BOOLEAN      NOT NULL DEFAULT FALSE,
    sort_order      INT          NOT NULL DEFAULT 100,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX idx_categories_system_name ON categories(LOWER(name)) WHERE user_id IS NULL;
CREATE UNIQUE INDEX idx_categories_user_name   ON categories(user_id, LOWER(name)) WHERE user_id IS NOT NULL;

CREATE TABLE expenses (
    id                  UUID         PRIMARY KEY,
    user_id             UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    sms_fingerprint     VARCHAR(64),
    status              VARCHAR(20)  NOT NULL,
    source              VARCHAR(20)  NOT NULL,
    amount_paise        BIGINT       NOT NULL CHECK (amount_paise > 0),
    currency            VARCHAR(3)   NOT NULL DEFAULT 'INR',
    direction           VARCHAR(10)  NOT NULL DEFAULT 'DEBIT',
    merchant            VARCHAR(160) NOT NULL,
    payment_instrument  VARCHAR(80),
    account_last4       VARCHAR(4),
    category_id         VARCHAR(64)  NOT NULL REFERENCES categories(id),
    occurred_at         TIMESTAMPTZ  NOT NULL,
    parser_rule_key     VARCHAR(80),
    parse_confidence    VARCHAR(16)  NOT NULL DEFAULT 'HIGH',
    notes               TEXT,
    deleted             BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX idx_expenses_user_fingerprint
    ON expenses(user_id, sms_fingerprint)
    WHERE sms_fingerprint IS NOT NULL;
CREATE INDEX idx_expenses_user_status_occurred ON expenses(user_id, status, occurred_at DESC) WHERE deleted = FALSE;
CREATE INDEX idx_expenses_user_updated         ON expenses(user_id, updated_at);

CREATE TABLE merchant_category_rules (
    id              UUID         PRIMARY KEY,
    user_id         UUID         REFERENCES users(id) ON DELETE CASCADE,
    keyword         VARCHAR(120) NOT NULL,
    category_id     VARCHAR(64)  NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
    priority        INT          NOT NULL DEFAULT 100,
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE UNIQUE INDEX idx_merchant_rules_global ON merchant_category_rules(keyword) WHERE user_id IS NULL;
CREATE UNIQUE INDEX idx_merchant_rules_user   ON merchant_category_rules(user_id, keyword) WHERE user_id IS NOT NULL;

CREATE SEQUENCE parser_rule_version_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE parser_rules (
    rule_key            VARCHAR(80)  PRIMARY KEY,
    bank_name           VARCHAR(60)  NOT NULL,
    tier                VARCHAR(20)  NOT NULL,
    sender_pattern      TEXT         NOT NULL,
    body_pattern        TEXT         NOT NULL,
    direction_default   VARCHAR(10)  NOT NULL DEFAULT 'DEBIT',
    instrument_type     VARCHAR(24)  NOT NULL,
    priority            INT          NOT NULL DEFAULT 50,
    version             BIGINT       NOT NULL DEFAULT nextval('parser_rule_version_seq'),
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    sample_masked_sms   TEXT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_parser_rules_version ON parser_rules(version);

CREATE TABLE unparsed_sms_reports (
    id                      UUID         PRIMARY KEY,
    template_hash           VARCHAR(64)  NOT NULL UNIQUE,
    sender_header           VARCHAR(64)  NOT NULL,
    masked_body             TEXT         NOT NULL,
    failure_reason          VARCHAR(64)  NOT NULL,
    client_rules_version    BIGINT       NOT NULL,
    occurrence_count        INT          NOT NULL DEFAULT 1,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'OPEN',
    resolved_rule_key       VARCHAR(80)  REFERENCES parser_rules(rule_key),
    first_reported_by       UUID         REFERENCES users(id) ON DELETE SET NULL,
    first_reported_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_reported_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_unparsed_reports_status ON unparsed_sms_reports(status, occurrence_count DESC);
