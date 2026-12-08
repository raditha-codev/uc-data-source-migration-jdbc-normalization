package com.workshop.loanservice.domain;

import com.workshop.loanservice.validation.FieldChecks;

import java.util.Arrays;
import java.util.Optional;

/**
 * A domain value with the short code the legacy CDW tables store and the display string the API returns.
 */
public interface LegacyCoded {

    String code();

    String displayName();

    /** Trims and uppercases {@code code}; empty for null, blank or unmapped codes. */
    static <E extends Enum<E> & LegacyCoded> Optional<E> fromCode(Class<E> type, String code) {
        String normalized = FieldChecks.normalizeCode(code);
        if (normalized == null || normalized.isEmpty()) {
            return Optional.empty();
        }
        return Arrays.stream(type.getEnumConstants())
                .filter(e -> e.code().equals(normalized))
                .findFirst();
    }

    /** Case-insensitive match on the trimmed display name. */
    static <E extends Enum<E> & LegacyCoded> Optional<E> fromDisplayName(Class<E> type, String displayName) {
        if (FieldChecks.isBlank(displayName)) {
            return Optional.empty();
        }
        String trimmed = displayName.trim();
        return Arrays.stream(type.getEnumConstants())
                .filter(e -> e.displayName().equalsIgnoreCase(trimmed))
                .findFirst();
    }
}
