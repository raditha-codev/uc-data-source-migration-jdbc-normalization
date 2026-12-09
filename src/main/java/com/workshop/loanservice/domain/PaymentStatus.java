package com.workshop.loanservice.domain;

import java.util.Optional;

/** Payment status ({@code CDW_PMT_HIST.PMT_STAT_CD} / {@code payments.status}). */
public enum PaymentStatus implements LegacyCoded {
    POSTED("PST", "Posted"),
    REVERSED("REV", "Reversed"),
    NSF("NSF", "Non-Sufficient Funds"),
    PENDING("PND", "Pending");

    private final String code;
    private final String displayName;

    PaymentStatus(String code, String displayName) {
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

    public static Optional<PaymentStatus> fromCode(String code) {
        return LegacyCoded.fromCode(PaymentStatus.class, code);
    }
}
