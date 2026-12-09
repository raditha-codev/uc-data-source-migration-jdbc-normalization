package com.workshop.loanservice.service;

import com.workshop.loanservice.domain.LegacyCoded;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PagedResponse;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.exception.InvalidRequestException;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Reads the modern schema and maps typed entities to the API DTOs. Code ↔ display conversion is
 * delegated to the {@code domain} enums; dates are rendered as MM/DD/YYYY as the legacy API did.
 */
@Service
@Transactional(readOnly = true)
public class LoanService {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu");
    private static final Sort BY_ID = Sort.by("id");

    /**
     * Newest first; ties by legacy PMT_SEQ_NBR, then surrogate id, both descending
     * (the legacy API broke ties by PMT_SEQ_NBR).
     */
    private static final Comparator<Payment> NEWEST_FIRST = Comparator
            .comparing(Payment::getPaymentDate, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Payment::getLegacySeqNbr, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Payment::getId, Comparator.nullsLast(Comparator.reverseOrder()));

    private final BorrowerRepository borrowerRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public LoanService(BorrowerRepository borrowerRepository,
                       LoanAccountRepository loanAccountRepository,
                       PaymentRepository paymentRepository) {
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    public List<LoanSummaryDto> getAllLoans() {
        return loanAccountRepository.findAll(BY_ID).stream()
                .map(this::toLoanSummary)
                .toList();
    }

    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        return toLoanSummary(findLoan(loanAccountNumber));
    }

    public List<BorrowerDto> getAllBorrowers() {
        return borrowerRepository.findAll(BY_ID).stream()
                .map(this::toBorrowerDto)
                .toList();
    }

    public BorrowerDto getBorrowerById(String borrowerId) {
        Borrower borrower = borrowerRepository.findByExternalId(borrowerId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);
        dto.setLoans(loanAccountRepository.findByBorrowerId(borrower.getId()).stream()
                .sorted(Comparator.comparing(LoanAccount::getId))
                .map(this::toLoanSummary)
                .toList());
        return dto;
    }

    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return paymentRepository.findByLoanAccountAccountNumberOrderByPaymentDateDesc(loanAccountNumber).stream()
                .sorted(NEWEST_FIRST)
                .map(this::toPaymentDto)
                .toList();
    }

    /**
     * Paginated payment history for an existing loan, filtered by an inclusive payment-date range and
     * payment type (legacy code or display name, case-insensitive).
     */
    public PagedResponse<PaymentDto> getPaymentHistory(String loanAccountNumber, LocalDate fromDate,
                                                       LocalDate toDate, String type, int page, int size) {
        if (page < 0) {
            throw new InvalidRequestException("page must be >= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new InvalidRequestException("fromDate must not be after toDate");
        }
        PaymentType paymentType = type == null || type.isBlank() ? null : resolvePaymentType(type);
        LoanAccount loan = findLoan(loanAccountNumber);

        boolean filterByDate = fromDate != null || toDate != null;
        List<Payment> filtered = paymentRepository.findByLoanAccountId(loan.getId()).stream()
                .filter(p -> paymentType == null || paymentType == p.getType())
                .filter(p -> !filterByDate || (p.getPaymentDate() != null
                        && (fromDate == null || !p.getPaymentDate().isBefore(fromDate))
                        && (toDate == null || !p.getPaymentDate().isAfter(toDate))))
                .sorted(NEWEST_FIRST)
                .toList();

        long offset = (long) page * size;
        List<PaymentDto> content = filtered.stream()
                .skip(offset)
                .limit(size)
                .map(this::toPaymentDto)
                .toList();
        int totalPages = (int) ((filtered.size() + (long) size - 1) / size);
        return new PagedResponse<>(content, page, size, filtered.size(), totalPages);
    }

    private LoanAccount findLoan(String loanAccountNumber) {
        return loanAccountRepository.findByAccountNumber(loanAccountNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found: " + loanAccountNumber));
    }

    private static PaymentType resolvePaymentType(String type) {
        return PaymentType.fromCodeOrDisplayName(type).orElseThrow(() -> new InvalidRequestException(
                "Unknown payment type '" + type + "'; expected one of "
                        + Arrays.stream(PaymentType.values()).map(PaymentType::code).toList()
                        + " or " + Arrays.stream(PaymentType.values()).map(PaymentType::displayName).toList()));
    }

    private LoanSummaryDto toLoanSummary(LoanAccount acct) {
        Borrower borrower = acct.getBorrower();
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(acct.getAccountNumber());
        dto.setBorrowerName(borrower.getFirstName() + " " + borrower.getLastName());
        dto.setProductDescription(acct.getProduct().getName());
        dto.setOriginalAmount(orZero(acct.getOriginalAmount()));
        dto.setCurrentBalance(orZero(acct.getCurrentBalance()));
        dto.setInterestRate(orZero(acct.getInterestRate()));
        dto.setMonthlyPayment(orZero(acct.getMonthlyPayment()));
        dto.setStatus(display(acct.getStatus()));
        dto.setOriginationDate(format(acct.getOriginationDate()));
        dto.setPropertyAddress(acct.getPropertyAddress() + ", " + acct.getPropertyCity()
                + ", " + acct.getPropertyState() + " " + acct.getPropertyZip());
        dto.setPropertyType(display(acct.getPropertyType()));
        return dto;
    }

    private BorrowerDto toBorrowerDto(Borrower borrower) {
        BorrowerDto dto = new BorrowerDto();
        dto.setId(borrower.getExternalId());
        String middle = borrower.getMiddleInitial() != null ? " " + borrower.getMiddleInitial() + "." : "";
        dto.setFullName(borrower.getFirstName() + middle + " " + borrower.getLastName());
        dto.setEmail(borrower.getEmail());
        dto.setPhone(borrower.getPhone());
        dto.setCity(borrower.getCity());
        dto.setState(borrower.getState());
        dto.setCreditScore(borrower.getCreditScore());
        dto.setEmploymentStatus(borrower.getEmploymentStatus());
        return dto;
    }

    private PaymentDto toPaymentDto(Payment pmt) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(pmt.getLegacySeqNbr() != null ? pmt.getLegacySeqNbr() : String.valueOf(pmt.getId()));
        dto.setLoanAccountNumber(pmt.getLoanAccount().getAccountNumber());
        dto.setPaymentDate(format(pmt.getPaymentDate()));
        dto.setTotalAmount(orZero(pmt.getTotalAmount()));
        dto.setPrincipalAmount(orZero(pmt.getPrincipalAmount()));
        dto.setInterestAmount(orZero(pmt.getInterestAmount()));
        dto.setEscrowAmount(orZero(pmt.getEscrowAmount()));
        dto.setLateFee(orZero(pmt.getLateFee()));
        dto.setType(display(pmt.getType()));
        dto.setStatus(display(pmt.getStatus()));
        return dto;
    }

    /** The legacy API reported blank amounts as 0. */
    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String display(LegacyCoded value) {
        return value != null ? value.displayName() : "Unknown";
    }

    private static String format(LocalDate date) {
        return date != null ? date.format(API_DATE) : null;
    }
}
