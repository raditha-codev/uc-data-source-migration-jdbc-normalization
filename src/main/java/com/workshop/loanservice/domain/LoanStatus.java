package com.workshop.loanservice.domain;

import java.util.Optional;

/** Loan account status ({@code CDW_LN_ACCT.LN_STAT_CD} / {@code loan_accounts.status}). */
public enum LoanStatus implements LegacyCoded {
    ACTIVE("ACT", "Active"),
    CLOSED("CLO", "Closed"),
    DEFAULT("DFT", "Default"),
    FORBEARANCE("FRB", "Forbearance");

    private final String code;
    private final String displayName;

    LoanStatus(String code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String displayName() {
        return displayName;
    }

    public static Optional<LoanStatus> fromCode(String code) {
        return LegacyCoded.fromCode(LoanStatus.class, code);
    }
}
