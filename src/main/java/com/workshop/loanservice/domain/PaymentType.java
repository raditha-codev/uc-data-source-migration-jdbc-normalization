package com.workshop.loanservice.domain;

import java.util.Optional;

/** Payment type ({@code CDW_PMT_HIST.PMT_TYP_CD} / {@code payments.type}). */
public enum PaymentType implements LegacyCoded {
    REGULAR("REG", "Regular"),
    EXTRA("EXT", "Extra"),
    PARTIAL("PRT", "Partial"),
    PREPAYMENT("PRE", "Prepayment");

    private final String code;
    private final String displayName;

    PaymentType(String code, String displayName) {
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

    public static Optional<PaymentType> fromCode(String code) {
        return LegacyCoded.fromCode(PaymentType.class, code);
    }

    /** Accepts a legacy code ({@code REG}) or a display name ({@code Regular}), case-insensitive. */
    public static Optional<PaymentType> fromCodeOrDisplayName(String value) {
        return fromCode(value).or(() -> LegacyCoded.fromDisplayName(PaymentType.class, value));
    }
}
