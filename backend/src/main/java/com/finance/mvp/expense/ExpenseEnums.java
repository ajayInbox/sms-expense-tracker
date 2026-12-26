package com.finance.mvp.expense;

public final class ExpenseEnums {

    private ExpenseEnums() {
    }

    public enum ExpenseStatus {
        DRAFT,
        CONFIRMED,
        IGNORED
    }

    public enum ExpenseSource {
        SMS_BACKFILL,
        SMS_LIVE,
        MANUAL
    }

    public enum ExpenseDirection {
        DEBIT,
        CREDIT,
        TRANSFER
    }

    public enum ParseConfidence {
        HIGH,
        MEDIUM,
        LOW
    }
}
