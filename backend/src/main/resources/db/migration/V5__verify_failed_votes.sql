CREATE TABLE IF NOT EXISTS unparsed_report_verify_failures (
    report_id UUID NOT NULL REFERENCES unparsed_sms_reports(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    rule_key VARCHAR(80) NOT NULL,
    failure_reason VARCHAR(64) NOT NULL,
    client_rules_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (report_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_verify_failures_rule_key
    ON unparsed_report_verify_failures (rule_key);
