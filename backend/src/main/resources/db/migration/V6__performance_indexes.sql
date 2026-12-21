CREATE INDEX IF NOT EXISTS idx_users_lower_email
    ON users (LOWER(email));

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_expires_at
    ON refresh_tokens (expires_at);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_revoked_created
    ON refresh_tokens (revoked, created_at);

CREATE INDEX IF NOT EXISTS idx_expenses_user_occurred_active
    ON expenses (user_id, occurred_at DESC)
    WHERE deleted = FALSE;
