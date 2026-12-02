package com.workshop.loanservice;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.validation.BorrowerValidator;
import com.workshop.loanservice.validation.FieldChecks;
import com.workshop.loanservice.validation.LoanAccountValidator;
import com.workshop.loanservice.validation.LoanProductValidator;
import com.workshop.loanservice.validation.PaymentValidator;
import com.workshop.loanservice.validation.RecordChecker;
import com.workshop.loanservice.validation.Severity;
import com.workshop.loanservice.validation.TableValidationResult;
import com.workshop.loanservice.validation.ValidationViolation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class DataQualityValidationTest {

    /** Runs the validators against the real seed data (schema-legacy.sql + data-legacy.sql). */
    @Nested
    @DataJpaTest
    class SeedData {

        @Autowired
        LegacyBorrowerRepository borrowers;
        @Autowired
        LegacyLoanAccountRepository loans;
        @Autowired
        LegacyLoanProductRepository products;
        @Autowired
        LegacyPaymentRepository payments;

        @Test
        void missingMiddleInitialOnB10005IsInfoOnly() {
            TableValidationResult result = new BorrowerValidator(borrowers).validate();
            assertThat(violations(result, "B-10005", RecordChecker.OPTIONAL_FIELD_MISSING))
                    .anySatisfy(v -> {
                        assertThat(v.message()).startsWith("BORR_MID_INIT").contains("NULL");
                        assertThat(v.severity()).isEqualTo(Severity.INFO);
                    });
            assertThat(result.violations()).noneMatch(v -> v.severity() == Severity.ERROR);
        }

        @Test
        void placeholderSsnsAreFlaggedForEveryBorrower() {
            TableValidationResult result = new BorrowerValidator(borrowers).validate();
            assertThat(result.violations()).filteredOn(v -> v.rule().equals(BorrowerValidator.PLACEHOLDER_SSN))
                    .extracting(ValidationViolation::recordId)
                    .containsExactlyInAnyOrder("B-10001", "B-10002", "B-10003", "B-10004", "B-10005");
        }

        @Test
        void activeLoanWithFifteenDelinquentDaysIsFlagged() {
            TableValidationResult result = loanValidator().validate();
            assertThat(result.violations()).filteredOn(v -> v.rule().equals(LoanAccountValidator.ACTIVE_BUT_DELINQUENT))
                    .singleElement()
                    .satisfies(v -> {
                        assertThat(v.recordId()).isEqualTo("LN-2018-00089");
                        assertThat(v.message()).contains("15");
                        assertThat(v.severity()).isEqualTo(Severity.WARNING);
                    });
        }

        @Test
        void escrowBalanceWithoutEscrowPaymentsIsFlagged() {
            TableValidationResult result = loanValidator().validate();
            assertThat(result.violations())
                    .filteredOn(v -> v.rule().equals(LoanAccountValidator.ESCROW_WITHOUT_ESCROW_PAYMENTS))
                    .extracting(ValidationViolation::recordId)
                    .containsExactlyInAnyOrder("LN-2018-00089", "LN-2021-00567", "LN-2017-00034");
        }

        @Test
        void ssnLastFourMatchingPhoneLastFourIsFlagged() {
            TableValidationResult result = loanValidator().validate();
            assertThat(result.violations()).filteredOn(v -> v.rule().equals(LoanAccountValidator.SSN_LAST4_MATCHES_PHONE))
                    .hasSize(5)
                    .allSatisfy(v -> assertThat(v.message()).doesNotContainPattern("\\d{4}"));
            assertThat(result.violations()).noneMatch(v -> v.rule().equals(LoanAccountValidator.DENORMALIZED_NAME_MISMATCH)
                    || v.rule().equals(LoanAccountValidator.ORPHAN_BORROWER)
                    || v.rule().equals(LoanAccountValidator.ORPHAN_PRODUCT));
        }

        @Test
        void lateFeeOnPmt2025110003IsDetected() {
            TableValidationResult result = new PaymentValidator(payments, loans, borrowers).validate();
            assertThat(violations(result, "PMT-2025110003", PaymentValidator.LATE_FEE_NOT_IN_TOTAL))
                    .singleElement()
                    .satisfies(v -> assertThat(v.message()).contains("47.50").contains("1077.05"));
            assertThat(violations(result, "PMT-2025110003", PaymentValidator.LATE_FEE_ASSESSED))
                    .singleElement()
                    .satisfies(v -> assertThat(v.message()).contains("17 days"));
        }

        @Test
        void componentSumMismatchOnLn201900142Payments() {
            TableValidationResult result = new PaymentValidator(payments, loans, borrowers).validate();
            assertThat(result.violations()).filteredOn(v -> v.rule().equals(PaymentValidator.COMPONENT_SUM_MISMATCH))
                    .extracting(ValidationViolation::recordId)
                    .containsExactlyInAnyOrder("PMT-2025120001", "PMT-2025110001");
        }

        @Test
        void seedProductsAreClean() {
            assertThat(new LoanProductValidator(products).validate().violations()).isEmpty();
        }

        private LoanAccountValidator loanValidator() {
            return new LoanAccountValidator(loans, borrowers, products, payments);
        }
    }

    @Nested
    class FieldChecksPrimitives {

        @ParameterizedTest
        @ValueSource(strings = {"", "   ", "\t"})
        void blankStringsAreMissing(String value) {
            assertThat(FieldChecks.isBlank(value)).isTrue();
        }

        @Test
        void amountsParseWithCommasNegativesAndParentheses() {
            assertThat(FieldChecks.parseAmount("1,487.02")).contains(new BigDecimal("1487.02"));
            assertThat(FieldChecks.parseAmount("1,500,000")).contains(new BigDecimal("1500000"));
            assertThat(FieldChecks.parseAmount(" 92,500 ")).contains(new BigDecimal("92500"));
            assertThat(FieldChecks.parseAmount("-250.00")).contains(new BigDecimal("-250.00"));
            assertThat(FieldChecks.parseAmount("(1,000.50)")).contains(new BigDecimal("-1000.50"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"1,23,456", "12,34", "1,,000", ",100", "100,", "1,000.5,0", "abc", "1 000", "(-5)", "--5"})
        void malformedAmountsAreRejected(String value) {
            assertThat(FieldChecks.parseAmount(value)).isEmpty();
        }

        @Test
        void datesAreStrictMmDdYyyy() {
            assertThat(FieldChecks.parseDate("02/30/2025")).isEmpty();
            assertThat(FieldChecks.parseDate("02/29/2025")).isEmpty();
            assertThat(FieldChecks.parseDate("13/01/2025")).isEmpty();
            assertThat(FieldChecks.parseDate("2/3/2025")).isEmpty();
            assertThat(FieldChecks.parseDate("2025-02-03")).isEmpty();
            assertThat(FieldChecks.parseDate("02/29/2024")).contains(LocalDate.of(2024, 2, 29));
            assertThat(FieldChecks.parseDate("02/29/2000")).contains(LocalDate.of(2000, 2, 29));
            assertThat(FieldChecks.parseDate("02/29/1900")).isEmpty();
        }

        @Test
        void decimalScaleCheck() {
            assertThat(FieldChecks.fitsDecimal(new BigDecimal("5.250"), 5, 3)).isTrue();
            assertThat(FieldChecks.fitsDecimal(new BigDecimal("5.2500"), 5, 3)).isTrue();
            assertThat(FieldChecks.fitsDecimal(new BigDecimal("5.2501"), 5, 3)).isFalse();
            assertThat(FieldChecks.fitsDecimal(new BigDecimal("99.999"), 5, 3)).isTrue();
            assertThat(FieldChecks.fitsDecimal(new BigDecimal("100.0"), 5, 3)).isFalse();
        }

        @Test
        void codesAreTrimmedAndUppercased() {
            assertThat(FieldChecks.normalizeCode(" act ")).isEqualTo("ACT");
            assertThat(FieldChecks.normalizeCode(null)).isNull();
        }
    }

    @Nested
    class SyntheticBorrowers {

        private final BorrowerValidator validator = new BorrowerValidator(mock(LegacyBorrowerRepository.class));

        @Test
        void blankRequiredFieldsAreErrors() {
            LegacyBorrower b = borrower("B-1");
            b.setFirstName("   ");
            b.setLastName("");
            TableValidationResult result = validator.validate(List.of(b));
            assertThat(violations(result, "B-1", RecordChecker.REQUIRED_FIELD_MISSING))
                    .extracting(ValidationViolation::message)
                    .anySatisfy(m -> assertThat(m).startsWith("BORR_FST_NM").contains("blank ('   ')"))
                    .anySatisfy(m -> assertThat(m).startsWith("BORR_LST_NM").contains("blank ('')"));
        }

        @Test
        void blankOptionalFieldIsInfo() {
            LegacyBorrower b = borrower("B-1");
            b.setAddressLine2("  ");
            assertThat(violations(validator.validate(List.of(b)), "B-1", RecordChecker.OPTIONAL_FIELD_MISSING))
                    .singleElement().extracting(ValidationViolation::severity).isEqualTo(Severity.INFO);
        }

        @Test
        void malformedValuesAreErrors() {
            LegacyBorrower b = borrower("B-1");
            b.setAnnualIncome("92,50");
            b.setDateOfBirth("02/30/1985");
            b.setCreditScore("900");
            b.setStateCode("Ill");
            TableValidationResult result = validator.validate(List.of(b));
            assertThat(rules(result)).contains(RecordChecker.INVALID_AMOUNT, RecordChecker.INVALID_DATE,
                    BorrowerValidator.INVALID_CREDIT_SCORE, BorrowerValidator.INVALID_STATE_CODE);
            assertThat(result.violations()).anySatisfy(v -> assertThat(v.message()).contains("'92,50'"));
        }

        @Test
        void lowercasePaddedStatusPassesDomainButWarnsWithRawValue() {
            LegacyBorrower b = borrower("B-1");
            b.setStatusCode(" act");
            TableValidationResult result = validator.validate(List.of(b));
            assertThat(rules(result)).doesNotContain(RecordChecker.INVALID_CODE);
            assertThat(violations(result, "B-1", RecordChecker.NON_CANONICAL_CODE))
                    .singleElement().satisfies(v -> {
                        assertThat(v.severity()).isEqualTo(Severity.WARNING);
                        assertThat(v.message()).contains("' act'").contains("'ACT'");
                    });
        }

        @Test
        void unknownStatusIsErrorWithRawValue() {
            LegacyBorrower b = borrower("B-1");
            b.setStatusCode("xx ");
            assertThat(violations(validator.validate(List.of(b)), "B-1", RecordChecker.INVALID_CODE))
                    .singleElement().satisfies(v -> assertThat(v.message()).contains("'xx '"));
        }

        @Test
        void emailWithoutAtSignIsWarning() {
            LegacyBorrower b = borrower("B-1");
            b.setEmail("someone.email.com");
            assertThat(violations(validator.validate(List.of(b)), "B-1", BorrowerValidator.INVALID_EMAIL)).hasSize(1);
        }

        @Test
        void duplicateIdsAfterTrimAreKeyedByRowNumber() {
            LegacyBorrower first = borrower("B-1");
            LegacyBorrower second = borrower(" B-1 ");
            LegacyBorrower blank = borrower("  ");
            TableValidationResult result = validator.validate(List.of(first, second, blank));
            assertThat(result.recordIds()).containsExactly("row:1", "row:2", "row:3");
            assertThat(result.violations()).filteredOn(v -> v.rule().equals(RecordChecker.DUPLICATE_ID))
                    .extracting(ValidationViolation::recordId).containsExactly("row:1", "row:2");
            assertThat(violations(result, "row:3", RecordChecker.REQUIRED_FIELD_MISSING))
                    .anySatisfy(v -> assertThat(v.message()).startsWith("BORR_ID"));
        }
    }

    @Nested
    class SyntheticLoans {

        private final LoanAccountValidator validator = new LoanAccountValidator(mock(LegacyLoanAccountRepository.class),
                mock(LegacyBorrowerRepository.class), mock(LegacyLoanProductRepository.class),
                mock(LegacyPaymentRepository.class));

        private TableValidationResult run(LegacyLoanAccount... accounts) {
            return validator.validate(List.of(accounts), List.of(borrower("B-1")), List.of(product("FXD30")), List.of());
        }

        @Test
        void validLoanHasNoErrorsOrWarnings() {
            assertThat(run(loan("LN-1")).violations()).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"5.2501", "4.12345", "100.000", "abc"})
        void interestRateMustFitDecimal5Scale3(String rate) {
            LegacyLoanAccount a = loan("LN-1");
            a.setInterestRate(rate);
            assertThat(violations(run(a), "LN-1", RecordChecker.INVALID_DECIMAL)).hasSize(1);
        }

        @Test
        void amountsMustFitModernTargetColumns() {
            LegacyLoanAccount a = loan("LN-1");
            a.setMonthlyPayment("1,487.025");          // loan_accounts.monthly_payment DECIMAL(10,2): scale
            a.setEscrowBalance("100,000,000.00");      // loan_accounts.escrow_balance DECIMAL(10,2): precision
            a.setOriginalAmount("285,000.00");         // trailing zeros still fit DECIMAL(12,2)
            assertThat(violations(run(a), "LN-1", RecordChecker.INVALID_DECIMAL))
                    .extracting(ValidationViolation::message)
                    .containsExactlyInAnyOrder(
                            "LN_PMT_AMT '1,487.025' does not fit DECIMAL(10,2)",
                            "LN_ESCROW_BAL '100,000,000.00' does not fit DECIMAL(10,2)");
        }

        @Test
        void interestRateWithTrailingZerosFits() {
            LegacyLoanAccount a = loan("LN-1");
            a.setInterestRate("4.7500");
            assertThat(run(a).violations()).isEmpty();
        }

        @Test
        void orphanBorrowerAndProductAreErrors() {
            LegacyLoanAccount a = loan("LN-1");
            a.setBorrowerId("B-404");
            a.setProductCode("NOPE");
            assertThat(rules(run(a))).contains(LoanAccountValidator.ORPHAN_BORROWER, LoanAccountValidator.ORPHAN_PRODUCT);
        }

        @Test
        void referenceMatchingOnlyAfterTrimIsOrphan() {
            LegacyLoanAccount a = loan("LN-1");
            a.setBorrowerId("B-1 ");
            a.setProductCode(" FXD30");
            assertThat(rules(run(a))).contains(LoanAccountValidator.ORPHAN_BORROWER, LoanAccountValidator.ORPHAN_PRODUCT);
        }

        @Test
        void crossFieldRules() {
            LegacyLoanAccount a = loan("LN-1");
            a.setMaturityDate("01/01/2019");
            a.setCurrentBalance("300,000.00");
            LegacyLoanAccount b = loan("LN-2");
            b.setCurrentBalance("(10.00)");
            TableValidationResult result = run(a, b);
            assertThat(violations(result, "LN-1", LoanAccountValidator.MATURITY_NOT_AFTER_ORIGINATION)).hasSize(1);
            assertThat(violations(result, "LN-1", LoanAccountValidator.BALANCE_EXCEEDS_ORIGINAL)).hasSize(1);
            assertThat(violations(result, "LN-2", LoanAccountValidator.NEGATIVE_BALANCE)).hasSize(1);
        }

        @Test
        void lowercasePropertyTypeIsNormalizedNotRejected() {
            LegacyLoanAccount a = loan("LN-1");
            a.setPropertyType(" sfr ");
            a.setStatusCode("dft");
            TableValidationResult result = run(a);
            assertThat(rules(result)).doesNotContain(RecordChecker.INVALID_CODE);
            assertThat(violations(result, "LN-1", RecordChecker.NON_CANONICAL_CODE)).hasSize(2);
        }

        @Test
        void negativeEscrowReversalDoesNotCountAsContribution() {
            LegacyLoanAccount a = loan("LN-1");
            a.setEscrowBalance("2,100.00");
            LegacyPayment reversal = payment("P-1");
            reversal.setEscrowAmount("-100.00");
            TableValidationResult result = validator.validate(List.of(a), List.of(borrower("B-1")),
                    List.of(product("FXD30")), List.of(reversal));
            assertThat(violations(result, "LN-1", LoanAccountValidator.ESCROW_WITHOUT_ESCROW_PAYMENTS)).hasSize(1);
        }

        @Test
        void denormalizedNameMismatchIsWarning() {
            LegacyLoanAccount a = loan("LN-1");
            a.setBorrowerLastName("Smith");
            assertThat(violations(run(a), "LN-1", LoanAccountValidator.DENORMALIZED_NAME_MISMATCH))
                    .singleElement().satisfies(v -> assertThat(v.message()).contains("'Smith'").contains("'Doe'"));
        }
    }

    @Nested
    class SyntheticProducts {

        private final LoanProductValidator validator = new LoanProductValidator(mock(LegacyLoanProductRepository.class));

        @ParameterizedTest
        @ValueSource(strings = {"12/31/9999", "99/99/9999", " 12/31/9999 "})
        void sentinelExpirationDatesAreValid(String sentinel) {
            LegacyLoanProduct p = product("P1");
            p.setExpirationDate(sentinel);
            TableValidationResult result = validator.validate(List.of(p));
            assertThat(result.violations()).allMatch(v -> v.severity() == Severity.INFO)
                    .extracting(ValidationViolation::rule).containsExactly(LoanProductValidator.SENTINEL_EXPIRATION_DATE);
        }

        @Test
        void minAboveMaxAndEffectiveAfterExpirationAreErrors() {
            LegacyLoanProduct p = product("P1");
            p.setMinAmount("2,000,000");
            p.setExpirationDate("12/31/2019");
            assertThat(rules(validator.validate(List.of(p))))
                    .contains(LoanProductValidator.MIN_EXCEEDS_MAX, LoanProductValidator.EFFECTIVE_AFTER_EXPIRATION);
        }

        @Test
        void blankProductCodeIsKeyedByRow() {
            TableValidationResult result = validator.validate(List.of(product("P1"), product("")));
            assertThat(result.recordIds()).containsExactly("P1", "row:2");
        }
    }

    @Nested
    class SyntheticPayments {

        private final PaymentValidator validator = new PaymentValidator(mock(LegacyPaymentRepository.class),
                mock(LegacyLoanAccountRepository.class), mock(LegacyBorrowerRepository.class));

        private TableValidationResult run(List<LegacyLoanAccount> loans, LegacyPayment... payments) {
            return validator.validate(List.of(payments), loans, List.of(borrower("B-1")));
        }

        @Test
        void validPaymentHasNoViolations() {
            assertThat(run(List.of(loan("LN-1")), payment("P-1")).violations()).isEmpty();
        }

        @Test
        void orphanLoanAndTwoHopOrphanBorrower() {
            LegacyLoanAccount orphanedLoan = loan("LN-2");
            orphanedLoan.setBorrowerId("B-404");
            LegacyPayment toMissingLoan = payment("P-1");
            toMissingLoan.setLoanAccountNumber("LN-404");
            LegacyPayment toOrphanedLoan = payment("P-2");
            toOrphanedLoan.setLoanAccountNumber("LN-2");
            TableValidationResult result = run(List.of(loan("LN-1"), orphanedLoan), toMissingLoan, toOrphanedLoan);
            assertThat(violations(result, "P-1", PaymentValidator.ORPHAN_LOAN)).hasSize(1);
            assertThat(violations(result, "P-2", PaymentValidator.ORPHAN_BORROWER_VIA_LOAN)).hasSize(1);
        }

        @Test
        void loanReferenceMatchingOnlyAfterTrimIsOrphan() {
            LegacyPayment p = payment("P-1");
            p.setLoanAccountNumber(" LN-1");
            assertThat(violations(run(List.of(loan("LN-1")), p), "P-1", PaymentValidator.ORPHAN_LOAN)).hasSize(1);
        }

        @Test
        void componentSumMismatchIsError() {
            LegacyPayment p = payment("P-1");
            p.setPrincipalAmount("500.00");
            assertThat(violations(run(List.of(loan("LN-1")), p), "P-1", PaymentValidator.COMPONENT_SUM_MISMATCH))
                    .singleElement().extracting(ValidationViolation::severity).isEqualTo(Severity.ERROR);
        }

        @Test
        void receivedBeforePaymentDateAndLateFeeTiming() {
            LegacyPayment early = payment("P-1");
            early.setReceivedDate("11/30/2025");
            LegacyPayment feeWithinGrace = payment("P-2");
            feeWithinGrace.setLateFee("25.00");
            feeWithinGrace.setTotalAmount("1,025.00");
            feeWithinGrace.setReceivedDate("12/05/2025");
            LegacyPayment lateNoFee = payment("P-3");
            lateNoFee.setReceivedDate("12/20/2025");
            TableValidationResult result = run(List.of(loan("LN-1")), early, feeWithinGrace, lateNoFee);
            assertThat(violations(result, "P-1", PaymentValidator.RECEIVED_BEFORE_PAYMENT_DATE)).hasSize(1);
            assertThat(violations(result, "P-2", PaymentValidator.LATE_FEE_WITHOUT_LATE_RECEIPT)).hasSize(1);
            assertThat(violations(result, "P-3", PaymentValidator.LATE_RECEIPT_WITHOUT_FEE)).hasSize(1);
        }

        @Test
        void unparseableLateFeeIsNotReportedAsMissingFee() {
            LegacyPayment p = payment("P-1");
            p.setReceivedDate("12/20/2025");
            p.setLateFee("4,7.50");
            TableValidationResult result = run(List.of(loan("LN-1")), p);
            assertThat(rules(result)).contains(RecordChecker.INVALID_AMOUNT)
                    .doesNotContain(PaymentValidator.LATE_RECEIPT_WITHOUT_FEE);
        }

        @Test
        void negativeAmountsFlaggedExceptOnReversals() {
            LegacyPayment negative = payment("P-1");
            negative.setTotalAmount("(1,000.00)");
            negative.setPrincipalAmount("-1,000.00");
            LegacyPayment reversal = payment("P-2");
            reversal.setStatusCode("REV");
            reversal.setTotalAmount("-1,000.00");
            reversal.setPrincipalAmount("-1,000.00");
            reversal.setLateFee("-25.00");
            reversal.setInterestAmount("-500.00");
            reversal.setEscrowAmount("-100.00");
            reversal.setTotalAmount("-1,625.00");
            TableValidationResult result = run(List.of(loan("LN-1")), negative, reversal);
            assertThat(violations(result, "P-1", PaymentValidator.NEGATIVE_AMOUNT)).hasSize(2);
            assertThat(violations(result, "P-2", PaymentValidator.NEGATIVE_AMOUNT)).isEmpty();
        }

        @Test
        void paddedCodesAreNormalized() {
            LegacyPayment p = payment("P-1");
            p.setTypeCode("reg ");
            p.setStatusCode(" pst");
            TableValidationResult result = run(List.of(loan("LN-1")), p);
            assertThat(violations(result, "P-1", RecordChecker.NON_CANONICAL_CODE)).hasSize(2);
            assertThat(rules(result)).doesNotContain(RecordChecker.INVALID_CODE);
        }
    }

    static List<ValidationViolation> violations(TableValidationResult result, String recordId, String rule) {
        return result.violations().stream()
                .filter(v -> v.recordId().equals(recordId) && v.rule().equals(rule))
                .toList();
    }

    static List<String> rules(TableValidationResult result) {
        return result.violations().stream().map(ValidationViolation::rule).toList();
    }

    static LegacyBorrower borrower(String id) {
        LegacyBorrower b = new LegacyBorrower();
        b.setBorrowerId(id);
        b.setFirstName("Jane");
        b.setLastName("Doe");
        b.setMiddleInitial("Q");
        b.setSsnEncrypted("a1b2c3d4e5f6");
        b.setDateOfBirth("02/29/1984");
        b.setAddressLine1("1 Main St");
        b.setAddressLine2("Unit 1");
        b.setCity("Springfield");
        b.setStateCode("IL");
        b.setZipCode("62701");
        b.setPhoneNumber("217-555-9999");
        b.setEmail("jane@example.com");
        b.setCreditScore("700");
        b.setEmploymentStatus("EMPLOYED");
        b.setAnnualIncome("92,500");
        b.setCreatedDate("01/15/2019");
        b.setUpdatedDate("11/03/2025");
        b.setStatusCode("ACT");
        b.setRecordType("PRI");
        return b;
    }

    static LegacyLoanProduct product(String code) {
        LegacyLoanProduct p = new LegacyLoanProduct();
        p.setProductCode(code);
        p.setDescription("30-Year Fixed");
        p.setTypeCode("FXD");
        p.setTermMonths("360");
        p.setRateType("FIXED");
        p.setMinAmount("50,000");
        p.setMaxAmount("1,500,000");
        p.setStatusCode("ACT");
        p.setEffectiveDate("01/01/2020");
        p.setExpirationDate("12/31/2099");
        return p;
    }

    static LegacyLoanAccount loan(String id) {
        LegacyLoanAccount a = new LegacyLoanAccount();
        a.setLoanAccountNumber(id);
        a.setBorrowerId("B-1");
        a.setBorrowerFirstName("Jane");
        a.setBorrowerLastName("Doe");
        a.setBorrowerSsnLast4("1234");
        a.setProductCode("FXD30");
        a.setOriginalAmount("285,000");
        a.setCurrentBalance("271,432.56");
        a.setInterestRate("4.750");
        a.setTermMonths("360");
        a.setMonthlyPayment("1,487.02");
        a.setOriginationDate("02/15/2019");
        a.setMaturityDate("02/15/2049");
        a.setFirstPaymentDate("03/15/2019");
        a.setNextPaymentDate("01/15/2026");
        a.setStatusCode("ACT");
        a.setDelinquencyDays("0");
        a.setEscrowBalance("0.00");
        a.setLtvPercent("82.5");
        a.setPropertyAddress("1 Main St");
        a.setPropertyCity("Springfield");
        a.setPropertyState("IL");
        a.setPropertyZip("62701");
        a.setPropertyType("SFR");
        a.setAppraisedValue("345,000");
        a.setCreatedDate("02/01/2019");
        a.setUpdatedDate("12/01/2025");
        return a;
    }

    static LegacyPayment payment(String id) {
        LegacyPayment p = new LegacyPayment();
        p.setPaymentSequenceNumber(id);
        p.setLoanAccountNumber("LN-1");
        p.setPaymentDate("12/01/2025");
        p.setTotalAmount("1,000.00");
        p.setPrincipalAmount("400.00");
        p.setInterestAmount("500.00");
        p.setEscrowAmount("100.00");
        p.setLateFee("0.00");
        p.setTypeCode("REG");
        p.setStatusCode("PST");
        p.setReceivedDate("12/01/2025");
        p.setProcessedDate("12/01/2025");
        p.setCreatedDate("12/01/2025");
        p.setUpdatedDate("12/01/2025");
        return p;
    }
}
