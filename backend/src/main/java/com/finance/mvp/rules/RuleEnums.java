package com.finance.mvp.rules;

public final class RuleEnums {

    private RuleEnums() {
    }

    public enum RuleTier {
        UPI,
        BANK_TEMPLATE,
        GENERIC
    }

    public enum InstrumentType {
        BANK_ACCOUNT,
        CREDIT_CARD,
        UPI,
        WALLET
    }

    public enum ReportStatus {
        OPEN,
        AI_GENERATING,
        AI_RULE_ACTIVE,
        NEEDS_ADMIN_REVIEW,
        RULE_CREATED,
        IGNORED_NOISE
    }

    public enum RuleSource {
        SEED,
        ADMIN,
        AI
    }
}
