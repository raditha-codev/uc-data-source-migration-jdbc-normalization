package com.workshop.loanservice.domain;

import java.util.Optional;

/** Property type ({@code CDW_LN_ACCT.PROP_TYP_CD} / {@code loan_accounts.property_type}, stored as the enum name). */
public enum PropertyType implements LegacyCoded {
    SINGLE_FAMILY("SFR", "Single Family Residence"),
    CONDOMINIUM("CND", "Condominium"),
    TOWNHOUSE("TWN", "Townhouse"),
    MULTI_FAMILY("MFR", "Multi-Family Residence");

    private final String code;
    private final String displayName;

    PropertyType(String code, String displayName) {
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

    public static Optional<PropertyType> fromCode(String code) {
        return LegacyCoded.fromCode(PropertyType.class, code);
    }
}
