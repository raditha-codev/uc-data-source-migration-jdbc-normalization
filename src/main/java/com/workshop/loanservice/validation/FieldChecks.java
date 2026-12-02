package com.workshop.loanservice.validation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared parsing primitives for legacy all-VARCHAR columns.
 */
public final class FieldChecks {

    private static final Pattern AMOUNT =
            Pattern.compile("^(-)?(\\d{1,3}(?:,\\d{3})+|\\d+)(\\.\\d+)?$");
    private static final Pattern PARENTHESIZED = Pattern.compile("^\\((.*)\\)$");
    private static final Pattern DATE_SHAPE = Pattern.compile("^\\d{2}/\\d{2}/\\d{4}$");
    private static final Pattern INTEGER = Pattern.compile("^[+-]?\\d+$");
    private static final DateTimeFormatter LEGACY_DATE =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private FieldChecks() {
    }

    /** True for NULL, '' and whitespace-only strings. */
    public static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * Parses amounts such as {@code 1,487.02}, {@code -250.00} or {@code (1,000.00)}.
     * Comma groups must be well formed ({@code 1,23,456} and {@code 12,34} are rejected).
     */
    public static Optional<BigDecimal> parseAmount(String value) {
        if (isBlank(value)) {
            return Optional.empty();
        }
        String text = value.trim();
        boolean negative = false;
        Matcher parens = PARENTHESIZED.matcher(text);
        if (parens.matches()) {
            text = parens.group(1).trim();
            if (text.startsWith("-")) {
                return Optional.empty();
            }
            negative = true;
        }
        Matcher m = AMOUNT.matcher(text);
        if (!m.matches()) {
            return Optional.empty();
        }
        BigDecimal amount = new BigDecimal(text.replace(",", ""));
        return Optional.of(negative ? amount.negate() : amount);
    }

    /** Strict MM/DD/YYYY: rejects 02/30/2025 and 2/3/2025, accepts 02/29/2024. */
    public static Optional<LocalDate> parseDate(String value) {
        if (isBlank(value)) {
            return Optional.empty();
        }
        String text = value.trim();
        if (!DATE_SHAPE.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(text, LEGACY_DATE));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    public static Optional<Integer> parseInteger(String value) {
        if (isBlank(value) || !INTEGER.matcher(value.trim()).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Plain decimal without thousands separators, e.g. an interest rate "5.250". */
    public static Optional<BigDecimal> parseDecimal(String value) {
        if (isBlank(value)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new BigDecimal(value.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * True when the value fits SQL DECIMAL(precision, scale) without rounding.
     * Trailing zeros are ignored ("5.2500" fits DECIMAL(5,3)); "5.2501" does not.
     */
    public static boolean fitsDecimal(BigDecimal value, int precision, int scale) {
        BigDecimal stripped = value.stripTrailingZeros();
        int actualScale = Math.max(stripped.scale(), 0);
        int integerDigits = stripped.precision() - stripped.scale();
        return actualScale <= scale && integerDigits <= precision - scale;
    }

    /** Trim + uppercase; null stays null. */
    public static String normalizeCode(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean inDomain(String value, Set<String> domain) {
        String normalized = normalizeCode(value);
        return normalized != null && domain.contains(normalized);
    }

    public static String trimToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
