package com.workshop.loanservice.validation;

import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

@Component
@Order(2)
public class LoanProductValidator implements ValidationRule {

    public static final String TABLE = "CDW_LN_PROD";

    public static final String MIN_EXCEEDS_MAX = "MIN_EXCEEDS_MAX";
    public static final String EFFECTIVE_AFTER_EXPIRATION = "EFFECTIVE_AFTER_EXPIRATION";
    public static final String SENTINEL_EXPIRATION_DATE = "SENTINEL_EXPIRATION_DATE";
    public static final String INVALID_TERM = "INVALID_TERM";

    static final Set<String> STATUS_CODES = Set.of("ACT", "INA");
    private static final Set<String> SENTINEL_LITERALS = Set.of("99/99/9999");
    private static final int SENTINEL_YEAR = 9999;

    private static final Map<String, Function<LegacyLoanProduct, String>> REQUIRED = new LinkedHashMap<>();
    private static final Map<String, Function<LegacyLoanProduct, String>> OPTIONAL = new LinkedHashMap<>();

    static {
        REQUIRED.put("PROD_CD", LegacyLoanProduct::getProductCode);
        REQUIRED.put("PROD_DESC_TXT", LegacyLoanProduct::getDescription);
        REQUIRED.put("PROD_TYP_CD", LegacyLoanProduct::getTypeCode);
        REQUIRED.put("PROD_TERM_MOS", LegacyLoanProduct::getTermMonths);
        REQUIRED.put("PROD_RT_TYP", LegacyLoanProduct::getRateType);
        REQUIRED.put("PROD_STAT_CD", LegacyLoanProduct::getStatusCode);
        REQUIRED.put("PROD_EFF_DT", LegacyLoanProduct::getEffectiveDate);

        OPTIONAL.put("PROD_MIN_AMT", LegacyLoanProduct::getMinAmount);
        OPTIONAL.put("PROD_MAX_AMT", LegacyLoanProduct::getMaxAmount);
        OPTIONAL.put("PROD_EXP_DT", LegacyLoanProduct::getExpirationDate);
    }

    private final LegacyLoanProductRepository productRepository;

    public LoanProductValidator(LegacyLoanProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Override
    public String table() {
        return TABLE;
    }

    @Override
    public TableValidationResult validate() {
        return validate(productRepository.findAll());
    }

    public TableValidationResult validate(List<LegacyLoanProduct> products) {
        RecordKeys keys = RecordKeys.assign(products, LegacyLoanProduct::getProductCode);
        List<ValidationViolation> violations = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            check(products.get(i), new RecordChecker(TABLE, keys.keyAt(i), violations), keys);
        }
        return new TableValidationResult(TABLE, keys.keys(), violations);
    }

    private void check(LegacyLoanProduct p, RecordChecker c, RecordKeys keys) {
        REQUIRED.forEach((column, getter) -> c.required(column, getter.apply(p)));
        OPTIONAL.forEach((column, getter) -> c.optional(column, getter.apply(p)));
        c.uniqueId("PROD_CD", p.getProductCode(), keys);

        c.integer("PROD_TERM_MOS", p.getTermMonths()).ifPresent(term -> {
            if (term <= 0) {
                c.error(INVALID_TERM, "PROD_TERM_MOS " + term + " must be positive");
            }
        });

        Optional<BigDecimal> min = c.amount("PROD_MIN_AMT", p.getMinAmount(), 12, 2);
        Optional<BigDecimal> max = c.amount("PROD_MAX_AMT", p.getMaxAmount(), 12, 2);
        if (min.isPresent() && max.isPresent() && min.get().compareTo(max.get()) > 0) {
            c.error(MIN_EXCEEDS_MAX, "PROD_MIN_AMT '" + p.getMinAmount() + "' exceeds PROD_MAX_AMT '" + p.getMaxAmount() + "'");
        }

        c.code("PROD_STAT_CD", p.getStatusCode(), STATUS_CODES);

        Optional<LocalDate> effective = c.date("PROD_EFF_DT", p.getEffectiveDate());
        Optional<LocalDate> expiration = expiration(p.getExpirationDate(), c);
        if (effective.isPresent() && expiration.isPresent() && effective.get().isAfter(expiration.get())) {
            c.error(EFFECTIVE_AFTER_EXPIRATION, "PROD_EFF_DT '" + p.getEffectiveDate()
                    + "' is after PROD_EXP_DT '" + p.getExpirationDate() + "'");
        }
    }

    /** Sentinel "never expires" values (12/31/9999, 99/99/9999) are valid and yield no date. */
    private Optional<LocalDate> expiration(String raw, RecordChecker c) {
        if (FieldChecks.isBlank(raw)) {
            return Optional.empty();
        }
        if (isSentinel(raw)) {
            c.info(SENTINEL_EXPIRATION_DATE, "PROD_EXP_DT '" + raw + "' is an open-ended sentinel; migrate as NULL");
            return Optional.empty();
        }
        return c.date("PROD_EXP_DT", raw);
    }

    public static boolean isSentinel(String raw) {
        String text = raw.trim();
        if (SENTINEL_LITERALS.contains(text)) {
            return true;
        }
        return FieldChecks.parseDate(text).map(d -> d.getYear() == SENTINEL_YEAR).orElse(false);
    }
}
