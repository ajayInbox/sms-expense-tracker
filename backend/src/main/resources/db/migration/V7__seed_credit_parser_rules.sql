INSERT INTO parser_rules (
    rule_key, bank_name, tier, sender_pattern, body_pattern,
    direction_default, instrument_type, priority, version, is_active,
    sample_masked_sms, rule_source, created_at, updated_at
) VALUES
(
    'generic_bank_credit_v1',
    'GENERIC',
    'GENERIC',
    '.*',
    '(?is)(?:rs\.?|inr|₹)\s*(?P<amount>[0-9,]+(?:\.[0-9]{1,2})?)\s+(?:has\s+been\s+|is\s+)?(?:credited|deposited)\s+(?:to|in)\s+(?:your\s+)?(?:(?P<bank>hdfc|icici|sbi|axis|kotak|idfc|yes|indusind|federal)\s+(?:bank\s+)?)?(?:a/c|\bac\b|\bacct\b|account)\s*(?:no\.?\s*)?(?:x+|\*+)(?P<last4>\d{4})(?:\s+on\s+[0-9]{1,2}[-/a-z0-9]+)?(?:\s+(?:by|from|via|info[:\s-]+)\s+(?P<merchant>[a-z0-9._@-]+(?:\s+[a-z0-9._&-]+){0,3}))?',
    'CREDIT',
    'BANK_ACCOUNT',
    102,
    nextval('parser_rule_version_seq'),
    TRUE,
    'Rs.8,888.88 has been credited to your HDFC Bank A/c XX0000 on 11-01-25 by merchant@upi',
    'SEED',
    NOW(),
    NOW()
),
(
    'generic_credit_fallback_v1',
    'GENERIC',
    'GENERIC',
    '.*',
    '(?is)(?:refund|cashback|credit|received)?.*?(?:rs\.?|inr|₹)\s*(?P<amount>[0-9,]+(?:\.[0-9]{1,2})?).*?(?:credited|refunded|refund|cashback|deposited|received).*?(?:(?:a/c|\bac\b|\bacct\b|card)\s*(?:ending\s+|no\.?\s*)?(?:x+|\*+)?(?P<last4>\d{4}))?(?:.*?(?:from|by|at|via|towards)\s+(?P<merchant>[a-z0-9._@-]+(?:\s+[a-z0-9._&-]+){0,3}))?',
    'CREDIT',
    'BANK_ACCOUNT',
    105,
    nextval('parser_rule_version_seq'),
    TRUE,
    'Refund of Rs.888.88 credited to A/c XX0000 from Amazon',
    'SEED',
    NOW(),
    NOW()
)
ON CONFLICT (rule_key) DO NOTHING;
