package com.workshop.loanservice.domain;

import java.util.Optional;

/** Borrower status ({@code CDW_BORR_MSTR.BORR_STAT_CD} / {@code borrowers.status}). */
public enum BorrowerStatus implements LegacyCoded {
    ACTIVE("ACT", "Active"),
    INACTIVE("INA", "Inactive");

    private final String code;
    private final String displayName;

    BorrowerStatus(String code, String displayName) {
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

    public static Optional<BorrowerStatus> fromCode(String code) {
        return LegacyCoded.fromCode(BorrowerStatus.class, code);
    }
}
