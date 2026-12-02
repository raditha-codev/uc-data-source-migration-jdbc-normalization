package com.workshop.loanservice.validation;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

@Component
@Order(1)
public class BorrowerValidator implements ValidationRule {

    public static final String TABLE = "CDW_BORR_MSTR";

    public static final String INVALID_CREDIT_SCORE = "INVALID_CREDIT_SCORE";
    public static final String INVALID_STATE_CODE = "INVALID_STATE_CODE";
    public static final String INVALID_EMAIL = "INVALID_EMAIL";
    public static final String NEGATIVE_AMOUNT = "NEGATIVE_AMOUNT";
    public static final String PLACEHOLDER_SSN = "PLACEHOLDER_SSN";

    static final Set<String> STATUS_CODES = Set.of("ACT", "INA");
    private static final Pattern STATE_CODE = Pattern.compile("^[A-Z]{2}$");
    private static final Pattern SSN_PLACEHOLDER = Pattern.compile("^ENC_X+_\\d+$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Function<LegacyBorrower, String>> REQUIRED = new LinkedHashMap<>();
    private static final Map<String, Function<LegacyBorrower, String>> OPTIONAL = new LinkedHashMap<>();

    static {
        REQUIRED.put("BORR_ID", LegacyBorrower::getBorrowerId);
        REQUIRED.put("BORR_FST_NM", LegacyBorrower::getFirstName);
        REQUIRED.put("BORR_LST_NM", LegacyBorrower::getLastName);
        REQUIRED.put("BORR_SSN_ENCR", LegacyBorrower::getSsnEncrypted);
        REQUIRED.put("BORR_DOB_DT", LegacyBorrower::getDateOfBirth);
        REQUIRED.put("BORR_ADDR_LN1", LegacyBorrower::getAddressLine1);
        REQUIRED.put("BORR_CTY_NM", LegacyBorrower::getCity);
        REQUIRED.put("BORR_ST_CD", LegacyBorrower::getStateCode);
        REQUIRED.put("BORR_ZIP_CD", LegacyBorrower::getZipCode);
        REQUIRED.put("BORR_STAT_CD", LegacyBorrower::getStatusCode);
        REQUIRED.put("BORR_CRET_DT", LegacyBorrower::getCreatedDate);

        OPTIONAL.put("BORR_MID_INIT", LegacyBorrower::getMiddleInitial);
        OPTIONAL.put("BORR_ADDR_LN2", LegacyBorrower::getAddressLine2);
        OPTIONAL.put("BORR_PH_NBR", LegacyBorrower::getPhoneNumber);
        OPTIONAL.put("BORR_EMAIL_ADDR", LegacyBorrower::getEmail);
        OPTIONAL.put("BORR_CRDT_SCR", LegacyBorrower::getCreditScore);
        OPTIONAL.put("BORR_EMP_STAT", LegacyBorrower::getEmploymentStatus);
        OPTIONAL.put("BORR_ANN_INCM", LegacyBorrower::getAnnualIncome);
        OPTIONAL.put("BORR_UPDT_DT", LegacyBorrower::getUpdatedDate);
        OPTIONAL.put("BORR_REC_TYP", LegacyBorrower::getRecordType);
    }

    private final LegacyBorrowerRepository borrowerRepository;

    public BorrowerValidator(LegacyBorrowerRepository borrowerRepository) {
        this.borrowerRepository = borrowerRepository;
    }

    @Override
    public String table() {
        return TABLE;
    }

    @Override
    public TableValidationResult validate() {
        return validate(borrowerRepository.findAll());
    }

    public TableValidationResult validate(List<LegacyBorrower> borrowers) {
        RecordKeys keys = RecordKeys.assign(borrowers, LegacyBorrower::getBorrowerId);
        List<ValidationViolation> violations = new ArrayList<>();
        for (int i = 0; i < borrowers.size(); i++) {
            check(borrowers.get(i), new RecordChecker(TABLE, keys.keyAt(i), violations), keys);
        }
        return new TableValidationResult(TABLE, keys.keys(), violations);
    }

    private void check(LegacyBorrower b, RecordChecker c, RecordKeys keys) {
        REQUIRED.forEach((column, getter) -> c.required(column, getter.apply(b)));
        OPTIONAL.forEach((column, getter) -> c.optional(column, getter.apply(b)));
        c.uniqueId("BORR_ID", b.getBorrowerId(), keys);

        c.date("BORR_DOB_DT", b.getDateOfBirth());
        c.date("BORR_CRET_DT", b.getCreatedDate());
        c.date("BORR_UPDT_DT", b.getUpdatedDate());

        if (!FieldChecks.isBlank(b.getCreditScore())) {
            FieldChecks.parseInteger(b.getCreditScore()).ifPresentOrElse(
                    score -> {
                        if (score < 300 || score > 850) {
                            c.error(INVALID_CREDIT_SCORE, "BORR_CRDT_SCR " + score + " is outside 300-850");
                        }
                    },
                    () -> c.error(INVALID_CREDIT_SCORE, "BORR_CRDT_SCR '" + b.getCreditScore() + "' is not an integer"));
        }

        c.amount("BORR_ANN_INCM", b.getAnnualIncome(), 12, 2).ifPresent(income -> {
            if (income.signum() < 0) {
                c.warn(NEGATIVE_AMOUNT, "BORR_ANN_INCM '" + b.getAnnualIncome() + "' is negative");
            }
        });

        c.code("BORR_STAT_CD", b.getStatusCode(), STATUS_CODES);

        String state = b.getStateCode();
        if (!FieldChecks.isBlank(state)) {
            String normalized = FieldChecks.normalizeCode(state);
            if (!STATE_CODE.matcher(normalized).matches()) {
                c.error(INVALID_STATE_CODE, "BORR_ST_CD '" + state + "' is not a 2-letter state code");
            } else if (!normalized.equals(state)) {
                c.warn(RecordChecker.NON_CANONICAL_CODE, "BORR_ST_CD '" + state + "' must be normalized to '" + normalized + "'");
            }
        }

        String email = b.getEmail();
        if (!FieldChecks.isBlank(email) && !email.contains("@")) {
            c.warn(INVALID_EMAIL, "BORR_EMAIL_ADDR '" + email + "' does not contain '@'");
        }

        String ssn = b.getSsnEncrypted();
        if (!FieldChecks.isBlank(ssn) && SSN_PLACEHOLDER.matcher(ssn.trim()).matches()) {
            c.warn(PLACEHOLDER_SSN, "BORR_SSN_ENCR '" + ssn + "' is a placeholder, not an encrypted SSN");
        }
    }
}
