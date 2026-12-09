package com.workshop.loanservice.service;

import com.workshop.loanservice.domain.BorrowerStatus;
import com.workshop.loanservice.domain.LoanStatus;
import com.workshop.loanservice.domain.PaymentStatus;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.domain.PropertyType;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.validation.FieldChecks;
import com.workshop.loanservice.validation.LoanProductValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * One-shot ETL from the legacy CDW_* tables into the modern schema, in FK order
 * (borrowers, products, accounts, payments), following {@code data/mappings/column_mappings.md}.
 * Rows with a missing required field, an unparseable value, an unmapped code or an unresolvable
 * FK are skipped and logged; a blank optional field becomes NULL (or the column default).
 * Does nothing when {@code borrowers} already has rows.
 */
@Service
public class DataMigrationService {

    private static final Logger log = LoggerFactory.getLogger(DataMigrationService.class);

    public record TableResult(String sourceTable, String targetTable, int migrated, int skipped) {
    }

    /** {@code executed} is false when the modern tables were already populated. */
    public record MigrationSummary(boolean executed, List<TableResult> tables) {
    }

    private final LegacyBorrowerRepository legacyBorrowers;
    private final LegacyLoanProductRepository legacyProducts;
    private final LegacyLoanAccountRepository legacyAccounts;
    private final LegacyPaymentRepository legacyPayments;
    private final BorrowerRepository borrowers;
    private final LoanProductRepository products;
    private final LoanAccountRepository accounts;
    private final PaymentRepository payments;

    public DataMigrationService(LegacyBorrowerRepository legacyBorrowers,
                                LegacyLoanProductRepository legacyProducts,
                                LegacyLoanAccountRepository legacyAccounts,
                                LegacyPaymentRepository legacyPayments,
                                BorrowerRepository borrowers,
                                LoanProductRepository products,
                                LoanAccountRepository accounts,
                                PaymentRepository payments) {
        this.legacyBorrowers = legacyBorrowers;
        this.legacyProducts = legacyProducts;
        this.legacyAccounts = legacyAccounts;
        this.legacyPayments = legacyPayments;
        this.borrowers = borrowers;
        this.products = products;
        this.accounts = accounts;
        this.payments = payments;
    }

    @Transactional
    public MigrationSummary migrate() {
        if (borrowers.count() > 0) {
            log.info("Data migration skipped: borrowers table is not empty");
            return new MigrationSummary(false, List.of());
        }
        List<TableResult> results = new ArrayList<>();
        Map<String, Borrower> borrowersById = migrateBorrowers(results);
        Map<String, LoanProduct> productsByCode = migrateProducts(results);
        Map<String, LoanAccount> accountsByNumber = migrateAccounts(borrowersById, productsByCode, results);
        migratePayments(accountsByNumber, results);
        results.forEach(r -> log.info("Migrated {} -> {}: {} migrated, {} skipped",
                r.sourceTable(), r.targetTable(), r.migrated(), r.skipped()));
        return new MigrationSummary(true, List.copyOf(results));
    }

    private Map<String, Borrower> migrateBorrowers(List<TableResult> results) {
        Map<String, Borrower> migrated = new HashMap<>();
        int skipped = 0;
        for (LegacyBorrower legacy : legacyBorrowers.findAll()) {
            Row row = new Row();
            Borrower b = new Borrower();
            b.setExternalId(row.key("BORR_ID", legacy.getBorrowerId()));
            b.setFirstName(row.required("BORR_FST_NM", legacy.getFirstName()));
            b.setLastName(row.required("BORR_LST_NM", legacy.getLastName()));
            b.setMiddleInitial(FieldChecks.trimToNull(legacy.getMiddleInitial()));
            b.setSsnHash(FieldChecks.trimToNull(legacy.getSsnEncrypted()));
            b.setDateOfBirth(row.date("BORR_DOB_DT", legacy.getDateOfBirth(), false));
            b.setAddressLine1(FieldChecks.trimToNull(legacy.getAddressLine1()));
            b.setAddressLine2(FieldChecks.trimToNull(legacy.getAddressLine2()));
            b.setCity(FieldChecks.trimToNull(legacy.getCity()));
            b.setState(FieldChecks.trimToNull(legacy.getStateCode()));
            b.setZipCode(FieldChecks.trimToNull(legacy.getZipCode()));
            b.setPhone(FieldChecks.trimToNull(legacy.getPhoneNumber()));
            b.setEmail(FieldChecks.trimToNull(legacy.getEmail()));
            b.setCreditScore(row.integer("BORR_CRDT_SCR", legacy.getCreditScore(), false));
            b.setEmploymentStatus(FieldChecks.trimToNull(legacy.getEmploymentStatus()));
            b.setAnnualIncome(row.amount("BORR_ANN_INCM", legacy.getAnnualIncome(), false, 12, 2));
            b.setStatus(row.code("BORR_STAT_CD", legacy.getStatusCode(), BorrowerStatus::fromCode));
            b.setCreatedAt(row.timestamp("BORR_CRET_DT", legacy.getCreatedDate()));
            b.setUpdatedAt(row.timestamp("BORR_UPDT_DT", legacy.getUpdatedDate()));
            if (b.getExternalId() != null && migrated.containsKey(b.getExternalId())) {
                row.problem("duplicate BORR_ID");
            }
            if (row.skip("CDW_BORR_MSTR", legacy.getBorrowerId())) {
                skipped++;
                continue;
            }
            migrated.put(b.getExternalId(), borrowers.save(b));
        }
        results.add(new TableResult("CDW_BORR_MSTR", "borrowers", migrated.size(), skipped));
        return migrated;
    }

    private Map<String, LoanProduct> migrateProducts(List<TableResult> results) {
        Map<String, LoanProduct> migrated = new HashMap<>();
        int skipped = 0;
        for (LegacyLoanProduct legacy : legacyProducts.findAll()) {
            Row row = new Row();
            LoanProduct p = new LoanProduct();
            p.setCode(row.key("PROD_CD", legacy.getProductCode()));
            p.setName(row.required("PROD_DESC_TXT", legacy.getDescription()));
            p.setType(row.required("PROD_TYP_CD", legacy.getTypeCode()));
            p.setTermMonths(row.integer("PROD_TERM_MOS", legacy.getTermMonths(), true));
            p.setRateType(row.required("PROD_RT_TYP", legacy.getRateType()));
            p.setMinAmount(row.amount("PROD_MIN_AMT", legacy.getMinAmount(), false, 12, 2));
            p.setMaxAmount(row.amount("PROD_MAX_AMT", legacy.getMaxAmount(), false, 12, 2));
            p.setActive(row.code("PROD_STAT_CD", legacy.getStatusCode(), DataMigrationService::productActive));
            p.setEffectiveDate(row.date("PROD_EFF_DT", legacy.getEffectiveDate(), false));
            p.setExpirationDate(openEnded(legacy.getExpirationDate())
                    ? null : row.date("PROD_EXP_DT", legacy.getExpirationDate(), false));
            if (p.getCode() != null && migrated.containsKey(p.getCode())) {
                row.problem("duplicate PROD_CD");
            }
            if (row.skip("CDW_LN_PROD", legacy.getProductCode())) {
                skipped++;
                continue;
            }
            migrated.put(p.getCode(), products.save(p));
        }
        results.add(new TableResult("CDW_LN_PROD", "loan_products", migrated.size(), skipped));
        return migrated;
    }

    private Map<String, LoanAccount> migrateAccounts(Map<String, Borrower> borrowersById,
                                                     Map<String, LoanProduct> productsByCode,
                                                     List<TableResult> results) {
        Map<String, LoanAccount> migrated = new HashMap<>();
        int skipped = 0;
        for (LegacyLoanAccount legacy : legacyAccounts.findAll()) {
            Row row = new Row();
            LoanAccount a = new LoanAccount();
            a.setAccountNumber(row.key("LN_ACCT_NBR", legacy.getLoanAccountNumber()));
            a.setBorrower(row.resolve("BORR_ID", legacy.getBorrowerId(), borrowersById));
            a.setProduct(row.resolve("PROD_CD", legacy.getProductCode(), productsByCode));
            a.setOriginalAmount(row.amount("LN_ORIG_AMT", legacy.getOriginalAmount(), true, 12, 2));
            a.setCurrentBalance(row.amount("LN_CURR_BAL", legacy.getCurrentBalance(), true, 12, 2));
            a.setInterestRate(row.decimal("LN_INT_RT", legacy.getInterestRate(), true, 5, 3));
            a.setTermMonths(row.integer("LN_TERM_MOS", legacy.getTermMonths(), true));
            a.setMonthlyPayment(row.amount("LN_PMT_AMT", legacy.getMonthlyPayment(), true, 10, 2));
            a.setOriginationDate(row.date("LN_ORIG_DT", legacy.getOriginationDate(), true));
            a.setMaturityDate(row.date("LN_MAT_DT", legacy.getMaturityDate(), true));
            a.setFirstPaymentDate(row.date("LN_1ST_PMT_DT", legacy.getFirstPaymentDate(), false));
            a.setNextPaymentDate(row.date("LN_NXT_PMT_DT", legacy.getNextPaymentDate(), false));
            a.setStatus(row.code("LN_STAT_CD", legacy.getStatusCode(), LoanStatus::fromCode));
            Integer delinquencyDays = row.integer("LN_DLQ_DAYS", legacy.getDelinquencyDays(), false);
            if (delinquencyDays != null) {
                a.setDelinquencyDays(delinquencyDays);
            }
            BigDecimal escrow = row.amount("LN_ESCROW_BAL", legacy.getEscrowBalance(), false, 10, 2);
            if (escrow != null) {
                a.setEscrowBalance(escrow);
            }
            a.setLtvPercent(row.decimal("LN_LTV_PCT", legacy.getLtvPercent(), false, 5, 2));
            a.setPropertyAddress(FieldChecks.trimToNull(legacy.getPropertyAddress()));
            a.setPropertyCity(FieldChecks.trimToNull(legacy.getPropertyCity()));
            a.setPropertyState(FieldChecks.trimToNull(legacy.getPropertyState()));
            a.setPropertyZip(FieldChecks.trimToNull(legacy.getPropertyZip()));
            a.setPropertyType(row.optionalCode("PROP_TYP_CD", legacy.getPropertyType(), PropertyType::fromCode));
            a.setAppraisedValue(row.amount("PROP_APRS_VAL", legacy.getAppraisedValue(), false, 12, 2));
            a.setCreatedAt(row.timestamp("LN_CRET_DT", legacy.getCreatedDate()));
            a.setUpdatedAt(row.timestamp("LN_UPDT_DT", legacy.getUpdatedDate()));
            if (a.getAccountNumber() != null && migrated.containsKey(a.getAccountNumber())) {
                row.problem("duplicate LN_ACCT_NBR");
            }
            if (row.skip("CDW_LN_ACCT", legacy.getLoanAccountNumber())) {
                skipped++;
                continue;
            }
            logDenormalizedMismatch(legacy, a.getBorrower());
            migrated.put(a.getAccountNumber(), accounts.save(a));
        }
        results.add(new TableResult("CDW_LN_ACCT", "loan_accounts", migrated.size(), skipped));
        return migrated;
    }

    private void migratePayments(Map<String, LoanAccount> accountsByNumber, List<TableResult> results) {
        Map<String, Payment> migrated = new HashMap<>();
        int skipped = 0;
        for (LegacyPayment legacy : legacyPayments.findAll()) {
            Row row = new Row();
            Payment p = new Payment();
            p.setLegacySeqNbr(row.key("PMT_SEQ_NBR", legacy.getPaymentSequenceNumber()));
            p.setLoanAccount(row.resolve("LN_ACCT_NBR", legacy.getLoanAccountNumber(), accountsByNumber));
            p.setPaymentDate(row.date("PMT_DT", legacy.getPaymentDate(), true));
            p.setTotalAmount(row.amount("PMT_AMT", legacy.getTotalAmount(), true, 10, 2));
            p.setPrincipalAmount(row.amount("PMT_PRIN_AMT", legacy.getPrincipalAmount(), false, 10, 2));
            p.setInterestAmount(row.amount("PMT_INT_AMT", legacy.getInterestAmount(), false, 10, 2));
            p.setEscrowAmount(row.amount("PMT_ESCROW_AMT", legacy.getEscrowAmount(), false, 10, 2));
            BigDecimal lateFee = row.amount("PMT_LATE_FEE", legacy.getLateFee(), false, 10, 2);
            if (lateFee != null) {
                p.setLateFee(lateFee);
            }
            p.setType(row.code("PMT_TYP_CD", legacy.getTypeCode(), PaymentType::fromCode));
            p.setStatus(row.code("PMT_STAT_CD", legacy.getStatusCode(), PaymentStatus::fromCode));
            p.setReceivedDate(row.date("PMT_RECV_DT", legacy.getReceivedDate(), false));
            p.setProcessedDate(row.date("PMT_PROC_DT", legacy.getProcessedDate(), false));
            p.setCreatedAt(row.timestamp("PMT_CRET_DT", legacy.getCreatedDate()));
            p.setUpdatedAt(row.timestamp("PMT_UPDT_DT", legacy.getUpdatedDate()));
            if (p.getLegacySeqNbr() != null && migrated.containsKey(p.getLegacySeqNbr())) {
                row.problem("duplicate PMT_SEQ_NBR");
            }
            if (row.skip("CDW_PMT_HIST", legacy.getPaymentSequenceNumber())) {
                skipped++;
                continue;
            }
            migrated.put(p.getLegacySeqNbr(), payments.save(p));
        }
        results.add(new TableResult("CDW_PMT_HIST", "payments", migrated.size(), skipped));
    }

    /** "Never expires" sentinels (99/99/9999, any year-9999 date) migrate as NULL. */
    private static boolean openEnded(String expirationDate) {
        return !FieldChecks.isBlank(expirationDate) && LoanProductValidator.isSentinel(expirationDate);
    }

    private static Optional<Boolean> productActive(String code) {
        return switch (Objects.requireNonNullElse(FieldChecks.normalizeCode(code), "")) {
            case "ACT" -> Optional.of(Boolean.TRUE);
            case "INA" -> Optional.of(Boolean.FALSE);
            default -> Optional.empty();
        };
    }

    /** The legacy loan row repeats the borrower's name; the modern row keeps only the FK. */
    private static void logDenormalizedMismatch(LegacyLoanAccount legacy, Borrower borrower) {
        String first = FieldChecks.trimToNull(legacy.getBorrowerFirstName());
        String last = FieldChecks.trimToNull(legacy.getBorrowerLastName());
        if ((first != null && !first.equals(borrower.getFirstName()))
                || (last != null && !last.equals(borrower.getLastName()))) {
            log.warn("CDW_LN_ACCT {}: denormalized borrower name '{} {}' differs from CDW_BORR_MSTR {} '{} {}'; "
                            + "keeping the borrower master", legacy.getLoanAccountNumber(), first, last,
                    borrower.getExternalId(), borrower.getFirstName(), borrower.getLastName());
        }
    }

    /** Collects conversion problems for one legacy row; converters return null when they record one. */
    private static final class Row {

        private final List<String> problems = new ArrayList<>();

        void problem(String message) {
            problems.add(message);
        }

        String required(String column, String value) {
            String trimmed = FieldChecks.trimToNull(value);
            if (trimmed == null) {
                problems.add(column + " is required");
            }
            return trimmed;
        }

        LocalDate date(String column, String value, boolean required) {
            return parse(column, value, required, FieldChecks::parseDate, "MM/DD/YYYY date");
        }

        LocalDateTime timestamp(String column, String value) {
            LocalDate date = date(column, value, false);
            return date == null ? null : date.atStartOfDay();
        }

        Integer integer(String column, String value, boolean required) {
            return parse(column, value, required, FieldChecks::parseInteger, "integer");
        }

        BigDecimal amount(String column, String value, boolean required, int precision, int scale) {
            return fits(column, parse(column, value, required, FieldChecks::parseAmount, "amount"), precision, scale);
        }

        BigDecimal decimal(String column, String value, boolean required, int precision, int scale) {
            return fits(column, parse(column, value, required, FieldChecks::parseDecimal, "decimal"), precision, scale);
        }

        <T> T code(String column, String value, Function<String, Optional<T>> parser) {
            if (FieldChecks.isBlank(value)) {
                problems.add(column + " is required");
                return null;
            }
            return optionalCode(column, value, parser);
        }

        <T> T optionalCode(String column, String value, Function<String, Optional<T>> parser) {
            if (FieldChecks.isBlank(value)) {
                return null;
            }
            Optional<T> parsed = parser.apply(value);
            if (parsed.isEmpty()) {
                problems.add(column + " has unmapped code '" + value + "'");
            }
            return parsed.orElse(null);
        }

        /** Keys are copied and matched exactly, as the legacy PK/FK lookups did; never trimmed. */
        String key(String column, String value) {
            if (FieldChecks.isBlank(value)) {
                problems.add(column + " is required");
                return null;
            }
            return value;
        }

        <T> T resolve(String column, String key, Map<String, T> migrated) {
            String exact = key(column, key);
            if (exact == null) {
                return null;
            }
            T target = migrated.get(exact);
            if (target == null) {
                problems.add(column + " '" + exact + "' has no migrated parent row");
            }
            return target;
        }

        boolean skip(String table, String id) {
            if (problems.isEmpty()) {
                return false;
            }
            log.warn("Skipping {} row {}: {}", table, id, String.join("; ", problems));
            return true;
        }

        private <T> T parse(String column, String value, boolean required,
                            Function<String, Optional<T>> parser, String expected) {
            if (FieldChecks.isBlank(value)) {
                if (required) {
                    problems.add(column + " is required");
                }
                return null;
            }
            Optional<T> parsed = parser.apply(value);
            if (parsed.isEmpty()) {
                problems.add(column + " '" + value + "' is not a valid " + expected);
            }
            return parsed.orElse(null);
        }

        private BigDecimal fits(String column, BigDecimal value, int precision, int scale) {
            if (value != null && !FieldChecks.fitsDecimal(value, precision, scale)) {
                problems.add(column + " " + value.toPlainString() + " exceeds DECIMAL(" + precision + "," + scale + ")");
                return null;
            }
            return value;
        }
    }
}
