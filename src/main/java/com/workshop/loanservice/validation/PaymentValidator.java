package com.workshop.loanservice.validation;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

@Component
@Order(4)
public class PaymentValidator implements ValidationRule {

    public static final String TABLE = "CDW_PMT_HIST";

    public static final String ORPHAN_LOAN = "ORPHAN_LOAN";
    public static final String ORPHAN_BORROWER_VIA_LOAN = "ORPHAN_BORROWER_VIA_LOAN";
    public static final String COMPONENT_SUM_MISMATCH = "COMPONENT_SUM_MISMATCH";
    public static final String LATE_FEE_NOT_IN_TOTAL = "LATE_FEE_NOT_IN_TOTAL";
    public static final String RECEIVED_BEFORE_PAYMENT_DATE = "RECEIVED_BEFORE_PAYMENT_DATE";
    public static final String LATE_FEE_ASSESSED = "LATE_FEE_ASSESSED";
    public static final String LATE_FEE_WITHOUT_LATE_RECEIPT = "LATE_FEE_WITHOUT_LATE_RECEIPT";
    public static final String LATE_RECEIPT_WITHOUT_FEE = "LATE_RECEIPT_WITHOUT_FEE";
    public static final String NEGATIVE_AMOUNT = "NEGATIVE_AMOUNT";

    static final Set<String> TYPE_CODES = Set.of("REG", "EXT", "PRT", "PRE");
    static final Set<String> STATUS_CODES = Set.of("PST", "REV", "NSF", "PND");
    static final BigDecimal SUM_TOLERANCE = new BigDecimal("0.01");
    static final int GRACE_PERIOD_DAYS = 15;

    private static final Map<String, Function<LegacyPayment, String>> REQUIRED = new LinkedHashMap<>();
    private static final Map<String, Function<LegacyPayment, String>> OPTIONAL = new LinkedHashMap<>();

    static {
        REQUIRED.put("PMT_SEQ_NBR", LegacyPayment::getPaymentSequenceNumber);
        REQUIRED.put("LN_ACCT_NBR", LegacyPayment::getLoanAccountNumber);
        REQUIRED.put("PMT_DT", LegacyPayment::getPaymentDate);
        REQUIRED.put("PMT_AMT", LegacyPayment::getTotalAmount);
        REQUIRED.put("PMT_TYP_CD", LegacyPayment::getTypeCode);
        REQUIRED.put("PMT_STAT_CD", LegacyPayment::getStatusCode);

        OPTIONAL.put("PMT_PRIN_AMT", LegacyPayment::getPrincipalAmount);
        OPTIONAL.put("PMT_INT_AMT", LegacyPayment::getInterestAmount);
        OPTIONAL.put("PMT_ESCROW_AMT", LegacyPayment::getEscrowAmount);
        OPTIONAL.put("PMT_LATE_FEE", LegacyPayment::getLateFee);
        OPTIONAL.put("PMT_RECV_DT", LegacyPayment::getReceivedDate);
        OPTIONAL.put("PMT_PROC_DT", LegacyPayment::getProcessedDate);
        OPTIONAL.put("PMT_CRET_DT", LegacyPayment::getCreatedDate);
        OPTIONAL.put("PMT_UPDT_DT", LegacyPayment::getUpdatedDate);
    }

    private final LegacyPaymentRepository paymentRepository;
    private final LegacyLoanAccountRepository loanAccountRepository;
    private final LegacyBorrowerRepository borrowerRepository;

    public PaymentValidator(LegacyPaymentRepository paymentRepository,
                            LegacyLoanAccountRepository loanAccountRepository,
                            LegacyBorrowerRepository borrowerRepository) {
        this.paymentRepository = paymentRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.borrowerRepository = borrowerRepository;
    }

    @Override
    public String table() {
        return TABLE;
    }

    @Override
    public TableValidationResult validate() {
        return validate(paymentRepository.findAll(), loanAccountRepository.findAll(), borrowerRepository.findAll());
    }

    public TableValidationResult validate(List<LegacyPayment> payments, List<LegacyLoanAccount> accounts,
                                          List<LegacyBorrower> borrowers) {
        Map<String, LegacyLoanAccount> loansById =
                LoanAccountValidator.indexById(accounts, LegacyLoanAccount::getLoanAccountNumber);
        Set<String> borrowerIds = LoanAccountValidator.indexById(borrowers, LegacyBorrower::getBorrowerId).keySet();

        RecordKeys keys = RecordKeys.assign(payments, LegacyPayment::getPaymentSequenceNumber);
        List<ValidationViolation> violations = new ArrayList<>();
        for (int i = 0; i < payments.size(); i++) {
            check(payments.get(i), new RecordChecker(TABLE, keys.keyAt(i), violations), keys, loansById, borrowerIds);
        }
        return new TableValidationResult(TABLE, keys.keys(), violations);
    }

    private void check(LegacyPayment p, RecordChecker c, RecordKeys keys,
                       Map<String, LegacyLoanAccount> loansById, Set<String> borrowerIds) {
        REQUIRED.forEach((column, getter) -> c.required(column, getter.apply(p)));
        OPTIONAL.forEach((column, getter) -> c.optional(column, getter.apply(p)));
        c.uniqueId("PMT_SEQ_NBR", p.getPaymentSequenceNumber(), keys);

        Optional<LocalDate> paymentDate = c.date("PMT_DT", p.getPaymentDate());
        Optional<LocalDate> receivedDate = c.date("PMT_RECV_DT", p.getReceivedDate());
        c.date("PMT_PROC_DT", p.getProcessedDate());
        c.date("PMT_CRET_DT", p.getCreatedDate());
        c.date("PMT_UPDT_DT", p.getUpdatedDate());

        Optional<BigDecimal> total = c.amount("PMT_AMT", p.getTotalAmount(), 10, 2);
        Optional<BigDecimal> principal = c.amount("PMT_PRIN_AMT", p.getPrincipalAmount(), 10, 2);
        Optional<BigDecimal> interest = c.amount("PMT_INT_AMT", p.getInterestAmount(), 10, 2);
        Optional<BigDecimal> escrow = c.amount("PMT_ESCROW_AMT", p.getEscrowAmount(), 10, 2);
        Optional<BigDecimal> lateFee = c.amount("PMT_LATE_FEE", p.getLateFee(), 10, 2);

        c.code("PMT_TYP_CD", p.getTypeCode(), TYPE_CODES);
        Optional<String> status = c.code("PMT_STAT_CD", p.getStatusCode(), STATUS_CODES);

        checkLoanReference(p, c, loansById, borrowerIds);

        boolean reversal = status.filter("REV"::equals).isPresent();
        if (!reversal) {
            checkNonNegative("PMT_AMT", p.getTotalAmount(), total, c);
            checkNonNegative("PMT_PRIN_AMT", p.getPrincipalAmount(), principal, c);
            checkNonNegative("PMT_INT_AMT", p.getInterestAmount(), interest, c);
            checkNonNegative("PMT_ESCROW_AMT", p.getEscrowAmount(), escrow, c);
            checkNonNegative("PMT_LATE_FEE", p.getLateFee(), lateFee, c);
        }

        if (total.isPresent() && parsedOrAbsent(p.getPrincipalAmount(), principal)
                && parsedOrAbsent(p.getInterestAmount(), interest)
                && parsedOrAbsent(p.getEscrowAmount(), escrow)
                && parsedOrAbsent(p.getLateFee(), lateFee)) {
            BigDecimal fee = lateFee.orElse(BigDecimal.ZERO);
            BigDecimal sum = principal.orElse(BigDecimal.ZERO)
                    .add(interest.orElse(BigDecimal.ZERO))
                    .add(escrow.orElse(BigDecimal.ZERO))
                    .add(fee);
            BigDecimal difference = sum.subtract(total.get());
            if (difference.abs().compareTo(SUM_TOLERANCE) > 0) {
                if (fee.signum() > 0 && difference.subtract(fee).abs().compareTo(SUM_TOLERANCE) <= 0) {
                    c.warn(LATE_FEE_NOT_IN_TOTAL, "PMT_LATE_FEE " + fee.toPlainString()
                            + " is recorded on the payment but excluded from PMT_AMT " + total.get().toPlainString());
                } else {
                    c.error(COMPONENT_SUM_MISMATCH, "principal + interest + escrow + late fee = " + sum.toPlainString()
                            + " but PMT_AMT is " + total.get().toPlainString()
                            + " (difference " + difference.toPlainString() + ")");
                }
            }
        }

        if (paymentDate.isPresent() && receivedDate.isPresent() && parsedOrAbsent(p.getLateFee(), lateFee)) {
            checkTiming(p, paymentDate.get(), receivedDate.get(), lateFee.orElse(BigDecimal.ZERO), c);
        }
    }

    private void checkLoanReference(LegacyPayment p, RecordChecker c,
                                    Map<String, LegacyLoanAccount> loansById, Set<String> borrowerIds) {
        String loanId = LoanAccountValidator.referenceKey(p.getLoanAccountNumber());
        if (loanId == null) {
            return;
        }
        LegacyLoanAccount loan = loansById.get(loanId);
        if (loan == null) {
            c.error(ORPHAN_LOAN, "LN_ACCT_NBR '" + p.getLoanAccountNumber() + "' does not exist in " + LoanAccountValidator.TABLE);
            return;
        }
        String borrowerId = LoanAccountValidator.referenceKey(loan.getBorrowerId());
        if (borrowerId == null || !borrowerIds.contains(borrowerId)) {
            c.error(ORPHAN_BORROWER_VIA_LOAN, "loan '" + loanId + "' references BORR_ID '" + loan.getBorrowerId()
                    + "' which does not exist in " + BorrowerValidator.TABLE);
        }
    }

    private void checkTiming(LegacyPayment p, LocalDate paymentDate, LocalDate receivedDate,
                             BigDecimal lateFee, RecordChecker c) {
        long daysLate = ChronoUnit.DAYS.between(paymentDate, receivedDate);
        if (daysLate < 0) {
            c.info(RECEIVED_BEFORE_PAYMENT_DATE, "PMT_RECV_DT '" + p.getReceivedDate()
                    + "' is before PMT_DT '" + p.getPaymentDate() + "'");
        }
        boolean beyondGrace = daysLate > GRACE_PERIOD_DAYS;
        if (lateFee.signum() > 0 && beyondGrace) {
            c.info(LATE_FEE_ASSESSED, "received " + daysLate + " days after PMT_DT (grace " + GRACE_PERIOD_DAYS
                    + " days); late fee " + lateFee.toPlainString() + " assessed");
        } else if (lateFee.signum() > 0) {
            c.warn(LATE_FEE_WITHOUT_LATE_RECEIPT, "late fee " + lateFee.toPlainString() + " charged but received "
                    + daysLate + " days after PMT_DT, within the " + GRACE_PERIOD_DAYS + "-day grace period");
        } else if (beyondGrace) {
            c.warn(LATE_RECEIPT_WITHOUT_FEE, "received " + daysLate + " days after PMT_DT (grace "
                    + GRACE_PERIOD_DAYS + " days) but no late fee was assessed");
        }
    }

    private static void checkNonNegative(String column, String raw, Optional<BigDecimal> value, RecordChecker c) {
        value.filter(v -> v.signum() < 0).ifPresent(v ->
                c.warn(NEGATIVE_AMOUNT, column + " '" + raw + "' is negative"));
    }

    private static boolean parsedOrAbsent(String raw, Optional<BigDecimal> parsed) {
        return FieldChecks.isBlank(raw) || parsed.isPresent();
    }
}
