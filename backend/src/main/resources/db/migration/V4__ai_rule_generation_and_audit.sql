-- V4__ai_rule_generation_and_audit.sql

ALTER TABLE parser_rules
    ADD COLUMN rule_source VARCHAR(16) NOT NULL DEFAULT 'ADMIN',
    ADD COLUMN source_report_id UUID REFERENCES unparsed_sms_reports(id) ON DELETE SET NULL,
    ADD COLUMN verify_failure_count INT NOT NULL DEFAULT 0;

UPDATE parser_rules SET rule_source = 'SEED';

ALTER TABLE unparsed_sms_reports
    ADD COLUMN ai_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN ai_last_error TEXT,
    ADD COLUMN ai_candidate_json JSONB,
    ADD COLUMN client_verify_failures INT NOT NULL DEFAULT 0;

CREATE TABLE ai_report_usage (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    usage_date DATE NOT NULL,
    report_count INT NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, usage_date)
);

CREATE TABLE ai_global_usage (
    usage_date DATE PRIMARY KEY,
    call_count INT NOT NULL DEFAULT 0
);
