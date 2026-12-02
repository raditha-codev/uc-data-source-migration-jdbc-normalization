package com.workshop.loanservice.validation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Applies the {@link FieldChecks} primitives to one record and collects violations.
 * Presence (required/optional) and format are checked separately, so a blank value
 * is reported once as missing and never again as malformed.
 */
public final class RecordChecker {

    public static final String REQUIRED_FIELD_MISSING = "REQUIRED_FIELD_MISSING";
    public static final String OPTIONAL_FIELD_MISSING = "OPTIONAL_FIELD_MISSING";
    public static final String DUPLICATE_ID = "DUPLICATE_ID";
    public static final String INVALID_DATE = "INVALID_DATE";
    public static final String INVALID_AMOUNT = "INVALID_AMOUNT";
    public static final String INVALID_INTEGER = "INVALID_INTEGER";
    public static final String INVALID_DECIMAL = "INVALID_DECIMAL";
    public static final String INVALID_CODE = "INVALID_CODE";
    public static final String NON_CANONICAL_CODE = "NON_CANONICAL_CODE";

    private final String table;
    private final String recordId;
    private final List<ValidationViolation> sink;

    public RecordChecker(String table, String recordId, List<ValidationViolation> sink) {
        this.table = table;
        this.recordId = recordId;
        this.sink = sink;
    }

    public void error(String rule, String message) {
        add(rule, message, Severity.ERROR);
    }

    public void warn(String rule, String message) {
        add(rule, message, Severity.WARNING);
    }

    public void info(String rule, String message) {
        add(rule, message, Severity.INFO);
    }

    private void add(String rule, String message, Severity severity) {
        sink.add(new ValidationViolation(table, recordId, rule, message, severity));
    }

    public void required(String column, String value) {
        if (FieldChecks.isBlank(value)) {
            error(REQUIRED_FIELD_MISSING, column + " is required but is " + describe(value));
        }
    }

    public void optional(String column, String value) {
        if (FieldChecks.isBlank(value)) {
            info(OPTIONAL_FIELD_MISSING, column + " is optional and is " + describe(value));
        }
    }

    public void uniqueId(String column, String rawId, RecordKeys keys) {
        List<Integer> rows = keys.duplicateRows(rawId);
        if (!rows.isEmpty()) {
            error(DUPLICATE_ID, column + " '" + rawId + "' is not unique (rows " + rows + ")");
        }
    }

    public Optional<LocalDate> date(String column, String value) {
        if (FieldChecks.isBlank(value)) {
            return Optional.empty();
        }
        Optional<LocalDate> parsed = FieldChecks.parseDate(value);
        if (parsed.isEmpty()) {
            error(INVALID_DATE, column + " '" + value + "' is not a valid MM/DD/YYYY date");
        }
        return parsed;
    }

    public Optional<BigDecimal> amount(String column, String value) {
        if (FieldChecks.isBlank(value)) {
            return Optional.empty();
        }
        Optional<BigDecimal> parsed = FieldChecks.parseAmount(value);
        if (parsed.isEmpty()) {
            error(INVALID_AMOUNT, column + " '" + value + "' is not a valid amount");
        }
        return parsed;
    }

    /** Parses an amount and checks it fits the modern DECIMAL(precision, scale) target column. */
    public Optional<BigDecimal> amount(String column, String value, int precision, int scale) {
        Optional<BigDecimal> parsed = amount(column, value);
        if (parsed.isPresent() && !FieldChecks.fitsDecimal(parsed.get(), precision, scale)) {
            error(INVALID_DECIMAL, column + " '" + value + "' does not fit DECIMAL(" + precision + "," + scale + ")");
            return Optional.empty();
        }
        return parsed;
    }

    public Optional<Integer> integer(String column, String value) {
        if (FieldChecks.isBlank(value)) {
            return Optional.empty();
        }
        Optional<Integer> parsed = FieldChecks.parseInteger(value);
        if (parsed.isEmpty()) {
            error(INVALID_INTEGER, column + " '" + value + "' is not an integer");
        }
        return parsed;
    }

    public Optional<BigDecimal> decimal(String column, String value, int precision, int scale) {
        if (FieldChecks.isBlank(value)) {
            return Optional.empty();
        }
        Optional<BigDecimal> parsed = FieldChecks.parseDecimal(value);
        if (parsed.isEmpty()) {
            error(INVALID_DECIMAL, column + " '" + value + "' is not a decimal number");
        } else if (!FieldChecks.fitsDecimal(parsed.get(), precision, scale)) {
            error(INVALID_DECIMAL, column + " '" + value + "' does not fit DECIMAL(" + precision + "," + scale + ")");
            return Optional.empty();
        }
        return parsed;
    }

    /**
     * Normalizes (trim + uppercase) before the domain check. Returns the normalized code
     * only when it is in the domain; a value that needed normalization is a warning
     * because the legacy expansion switch in LoanService matches exact codes only.
     */
    public Optional<String> code(String column, String value, Set<String> domain) {
        if (FieldChecks.isBlank(value)) {
            return Optional.empty();
        }
        String normalized = FieldChecks.normalizeCode(value);
        if (!domain.contains(normalized)) {
            error(INVALID_CODE, column + " '" + value + "' is not one of " + new TreeSet<>(domain));
            return Optional.empty();
        }
        if (!normalized.equals(value)) {
            warn(NON_CANONICAL_CODE, column + " '" + value + "' must be normalized to '" + normalized + "'");
        }
        return Optional.of(normalized);
    }

    private static String describe(String value) {
        return value == null ? "NULL" : "blank ('" + value + "')";
    }
}
