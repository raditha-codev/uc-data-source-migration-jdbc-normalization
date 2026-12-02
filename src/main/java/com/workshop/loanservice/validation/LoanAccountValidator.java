package com.workshop.loanservice.validation;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@Order(3)
public class LoanAccountValidator implements ValidationRule {

    public static final String TABLE = "CDW_LN_ACCT";

    public static final String ORPHAN_BORROWER = "ORPHAN_BORROWER";
    public static final String ORPHAN_PRODUCT = "ORPHAN_PRODUCT";
    public static final String MATURITY_NOT_AFTER_ORIGINATION = "MATURITY_NOT_AFTER_ORIGINATION";
    public static final String NEGATIVE_BALANCE = "NEGATIVE_BALANCE";
    public static final String BALANCE_EXCEEDS_ORIGINAL = "BALANCE_EXCEEDS_ORIGINAL";
    public static final String ACTIVE_BUT_DELINQUENT = "ACTIVE_BUT_DELINQUENT";
    public static final String ESCROW_WITHOUT_ESCROW_PAYMENTS = "ESCROW_WITHOUT_ESCROW_PAYMENTS";
    public static final String DENORMALIZED_NAME_MISMATCH = "DENORMALIZED_NAME_MISMATCH";
    public static final String SSN_LAST4_MATCHES_PHONE = "SSN_LAST4_MATCHES_PHONE";
    public static final String NEGATIVE_DELINQUENCY = "NEGATIVE_DELINQUENCY";

    static final Set<String> STATUS_CODES = Set.of("ACT", "CLO", "DFT", "FRB");
    static final Set<String> PROPERTY_TYPES = Set.of("SFR", "CND", "MFR", "TWN");

    private static final Map<String, Function<LegacyLoanAccount, String>> REQUIRED = new LinkedHashMap<>();
    private static final Map<String, Function<LegacyLoanAccount, String>> OPTIONAL = new LinkedHashMap<>();

    static {
        REQUIRED.put("LN_ACCT_NBR", LegacyLoanAccount::getLoanAccountNumber);
        REQUIRED.put("BORR_ID", LegacyLoanAccount::getBorrowerId);
        REQUIRED.put("PROD_CD", LegacyLoanAccount::getProductCode);
        REQUIRED.put("LN_ORIG_AMT", LegacyLoanAccount::getOriginalAmount);
        REQUIRED.put("LN_CURR_BAL", LegacyLoanAccount::getCurrentBalance);
        REQUIRED.put("LN_INT_RT", LegacyLoanAccount::getInterestRate);
        REQUIRED.put("LN_TERM_MOS", LegacyLoanAccount::getTermMonths);
        REQUIRED.put("LN_PMT_AMT", LegacyLoanAccount::getMonthlyPayment);
        REQUIRED.put("LN_ORIG_DT", LegacyLoanAccount::getOriginationDate);
        REQUIRED.put("LN_MAT_DT", LegacyLoanAccount::getMaturityDate);
        REQUIRED.put("LN_STAT_CD", LegacyLoanAccount::getStatusCode);

        OPTIONAL.put("BORR_FST_NM", LegacyLoanAccount::getBorrowerFirstName);
        OPTIONAL.put("BORR_LST_NM", LegacyLoanAccount::getBorrowerLastName);
        OPTIONAL.put("BORR_SSN_LST4", LegacyLoanAccount::getBorrowerSsnLast4);
        OPTIONAL.put("LN_1ST_PMT_DT", LegacyLoanAccount::getFirstPaymentDate);
        OPTIONAL.put("LN_NXT_PMT_DT", LegacyLoanAccount::getNextPaymentDate);
        OPTIONAL.put("LN_DLQ_DAYS", LegacyLoanAccount::getDelinquencyDays);
        OPTIONAL.put("LN_ESCROW_BAL", LegacyLoanAccount::getEscrowBalance);
        OPTIONAL.put("LN_LTV_PCT", LegacyLoanAccount::getLtvPercent);
        OPTIONAL.put("PROP_ADDR_LN1", LegacyLoanAccount::getPropertyAddress);
        OPTIONAL.put("PROP_CTY_NM", LegacyLoanAccount::getPropertyCity);
        OPTIONAL.put("PROP_ST_CD", LegacyLoanAccount::getPropertyState);
        OPTIONAL.put("PROP_ZIP_CD", LegacyLoanAccount::getPropertyZip);
        OPTIONAL.put("PROP_TYP_CD", LegacyLoanAccount::getPropertyType);
        OPTIONAL.put("PROP_APRS_VAL", LegacyLoanAccount::getAppraisedValue);
        OPTIONAL.put("LN_CRET_DT", LegacyLoanAccount::getCreatedDate);
        OPTIONAL.put("LN_UPDT_DT", LegacyLoanAccount::getUpdatedDate);
    }

    private final LegacyLoanAccountRepository loanAccountRepository;
    private final LegacyBorrowerRepository borrowerRepository;
    private final LegacyLoanProductRepository productRepository;
    private final LegacyPaymentRepository paymentRepository;

    public LoanAccountValidator(LegacyLoanAccountRepository loanAccountRepository,
                                LegacyBorrowerRepository borrowerRepository,
                                LegacyLoanProductRepository productRepository,
                                LegacyPaymentRepository paymentRepository) {
        this.loanAccountRepository = loanAccountRepository;
        this.borrowerRepository = borrowerRepository;
        this.productRepository = productRepository;
        this.paymentRepository = paymentRepository;
    }

    @Override
    public String table() {
        return TABLE;
    }

    @Override
    public TableValidationResult validate() {
        return validate(loanAccountRepository.findAll(), borrowerRepository.findAll(),
                productRepository.findAll(), paymentRepository.findAll());
    }

    public TableValidationResult validate(List<LegacyLoanAccount> accounts, List<LegacyBorrower> borrowers,
                                          List<LegacyLoanProduct> products, List<LegacyPayment> payments) {
        Map<String, LegacyBorrower> borrowersById = indexById(borrowers, LegacyBorrower::getBorrowerId);
        Set<String> productCodes = indexById(products, LegacyLoanProduct::getProductCode).keySet();
        Map<String, BigDecimal> escrowPaidByLoan = escrowPaidByLoan(payments);

        RecordKeys keys = RecordKeys.assign(accounts, LegacyLoanAccount::getLoanAccountNumber);
        List<ValidationViolation> violations = new ArrayList<>();
        for (int i = 0; i < accounts.size(); i++) {
            RecordChecker c = new RecordChecker(TABLE, keys.keyAt(i), violations);
            check(accounts.get(i), c, keys, borrowersById, productCodes, escrowPaidByLoan);
        }
        return new TableValidationResult(TABLE, keys.keys(), violations);
    }

    private void check(LegacyLoanAccount a, RecordChecker c, RecordKeys keys,
                       Map<String, LegacyBorrower> borrowersById, Set<String> productCodes,
                       Map<String, BigDecimal> escrowPaidByLoan) {
        REQUIRED.forEach((column, getter) -> c.required(column, getter.apply(a)));
        OPTIONAL.forEach((column, getter) -> c.optional(column, getter.apply(a)));
        c.uniqueId("LN_ACCT_NBR", a.getLoanAccountNumber(), keys);

        Optional<LocalDate> originated = c.date("LN_ORIG_DT", a.getOriginationDate());
        Optional<LocalDate> matures = c.date("LN_MAT_DT", a.getMaturityDate());
        c.date("LN_1ST_PMT_DT", a.getFirstPaymentDate());
        c.date("LN_NXT_PMT_DT", a.getNextPaymentDate());
        c.date("LN_CRET_DT", a.getCreatedDate());
        c.date("LN_UPDT_DT", a.getUpdatedDate());

        Optional<BigDecimal> originalAmount = c.amount("LN_ORIG_AMT", a.getOriginalAmount(), 12, 2);
        Optional<BigDecimal> currentBalance = c.amount("LN_CURR_BAL", a.getCurrentBalance(), 12, 2);
        c.amount("LN_PMT_AMT", a.getMonthlyPayment(), 10, 2);
        Optional<BigDecimal> escrowBalance = c.amount("LN_ESCROW_BAL", a.getEscrowBalance(), 10, 2);
        c.amount("PROP_APRS_VAL", a.getAppraisedValue(), 12, 2);
        c.decimal("LN_INT_RT", a.getInterestRate(), 5, 3);
        c.decimal("LN_LTV_PCT", a.getLtvPercent(), 5, 2);
        c.integer("LN_TERM_MOS", a.getTermMonths());
        Optional<Integer> delinquencyDays = c.integer("LN_DLQ_DAYS", a.getDelinquencyDays());

        Optional<String> status = c.code("LN_STAT_CD", a.getStatusCode(), STATUS_CODES);
        c.code("PROP_TYP_CD", a.getPropertyType(), PROPERTY_TYPES);

        String borrowerId = referenceKey(a.getBorrowerId());
        LegacyBorrower borrower = borrowerId == null ? null : borrowersById.get(borrowerId);
        if (borrowerId != null && borrower == null) {
            c.error(ORPHAN_BORROWER, "BORR_ID '" + a.getBorrowerId() + "' does not exist in " + BorrowerValidator.TABLE);
        }
        String productCode = referenceKey(a.getProductCode());
        if (productCode != null && !productCodes.contains(productCode)) {
            c.error(ORPHAN_PRODUCT, "PROD_CD '" + a.getProductCode() + "' does not exist in " + LoanProductValidator.TABLE);
        }

        if (originated.isPresent() && matures.isPresent() && !matures.get().isAfter(originated.get())) {
            c.error(MATURITY_NOT_AFTER_ORIGINATION, "LN_MAT_DT '" + a.getMaturityDate()
                    + "' is not after LN_ORIG_DT '" + a.getOriginationDate() + "'");
        }

        currentBalance.ifPresent(balance -> {
            if (balance.signum() < 0) {
                c.error(NEGATIVE_BALANCE, "LN_CURR_BAL '" + a.getCurrentBalance() + "' is negative");
            }
            originalAmount.filter(orig -> balance.compareTo(orig) > 0).ifPresent(orig ->
                    c.warn(BALANCE_EXCEEDS_ORIGINAL, "LN_CURR_BAL '" + a.getCurrentBalance()
                            + "' exceeds LN_ORIG_AMT '" + a.getOriginalAmount() + "'"));
        });

        delinquencyDays.ifPresent(days -> {
            if (days < 0) {
                c.error(NEGATIVE_DELINQUENCY, "LN_DLQ_DAYS " + days + " is negative");
            } else if (days > 0 && status.filter("ACT"::equals).isPresent()) {
                c.warn(ACTIVE_BUT_DELINQUENT, "LN_STAT_CD '" + a.getStatusCode() + "' (Active) but LN_DLQ_DAYS is " + days);
            }
        });

        escrowBalance.filter(bal -> bal.signum() > 0).ifPresent(bal -> {
            String loanId = referenceKey(a.getLoanAccountNumber());
            BigDecimal paid = loanId == null ? BigDecimal.ZERO : escrowPaidByLoan.getOrDefault(loanId, BigDecimal.ZERO);
            if (paid.signum() == 0) {
                c.warn(ESCROW_WITHOUT_ESCROW_PAYMENTS, "LN_ESCROW_BAL '" + a.getEscrowBalance()
                        + "' is positive but no payment in " + PaymentValidator.TABLE + " has escrow > 0");
            }
        });

        if (borrower != null) {
            checkDenormalizedName("BORR_FST_NM", a.getBorrowerFirstName(), borrower.getFirstName(), c);
            checkDenormalizedName("BORR_LST_NM", a.getBorrowerLastName(), borrower.getLastName(), c);
            String ssnLast4 = FieldChecks.trimToNull(a.getBorrowerSsnLast4());
            String phoneLast4 = lastFourDigits(borrower.getPhoneNumber());
            if (ssnLast4 != null && ssnLast4.equals(phoneLast4)) {
                c.warn(SSN_LAST4_MATCHES_PHONE, "BORR_SSN_LST4 equals the last 4 digits of BORR_PH_NBR"
                        + " (values withheld)");
            }
        }
    }

    private static void checkDenormalizedName(String column, String embedded, String master, RecordChecker c) {
        String left = FieldChecks.trimToNull(embedded);
        String right = FieldChecks.trimToNull(master);
        if (left != null && !left.equalsIgnoreCase(Objects.requireNonNullElse(right, ""))) {
            c.warn(DENORMALIZED_NAME_MISMATCH, column + " '" + embedded + "' does not match "
                    + BorrowerValidator.TABLE + " value '" + master + "'");
        }
    }

    private static String lastFourDigits(String phone) {
        if (phone == null) {
            return null;
        }
        String digits = phone.replaceAll("\\D", "");
        return digits.length() < 4 ? null : digits.substring(digits.length() - 4);
    }

    private static Map<String, BigDecimal> escrowPaidByLoan(List<LegacyPayment> payments) {
        Map<String, BigDecimal> paid = new HashMap<>();
        for (LegacyPayment p : payments) {
            String loanId = referenceKey(p.getLoanAccountNumber());
            if (loanId == null) {
                continue;
            }
            BigDecimal escrow = FieldChecks.parseAmount(p.getEscrowAmount()).orElse(BigDecimal.ZERO);
            if (escrow.signum() > 0) {
                paid.merge(loanId, escrow, BigDecimal::add);
            }
        }
        return paid;
    }

    /**
     * Indexes parents by their stored key, untrimmed: the migration resolves foreign keys by exact
     * value, so a reference that matches only after trimming is an orphan.
     */
    static <T> Map<String, T> indexById(List<T> records, Function<T, String> idGetter) {
        return records.stream()
                .filter(r -> referenceKey(idGetter.apply(r)) != null)
                .collect(Collectors.toMap(r -> idGetter.apply(r), r -> r, (first, dup) -> first));
    }

    /** Stored key as-is, or null when blank. */
    static String referenceKey(String value) {
        return FieldChecks.isBlank(value) ? null : value;
    }
}
