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
        RULE_CREATED,
        IGNORED_NOISE
    }
}
