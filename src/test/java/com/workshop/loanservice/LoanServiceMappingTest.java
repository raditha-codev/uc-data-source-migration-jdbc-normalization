package com.workshop.loanservice;

import com.workshop.loanservice.domain.PaymentStatus;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.workshop.loanservice.ModernEntityFixtures.LOAN;
import static com.workshop.loanservice.ModernEntityFixtures.borrower;
import static com.workshop.loanservice.ModernEntityFixtures.loan;
import static com.workshop.loanservice.ModernEntityFixtures.payment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Modern entity → DTO mapping; display strings come from the domain enums. */
class LoanServiceMappingTest {

    private final BorrowerRepository borrowers = mock(BorrowerRepository.class);
    private final LoanAccountRepository loans = mock(LoanAccountRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final LoanService service = new LoanService(borrowers, loans, payments);

    @Test
    void mapsLoanSummaryFromRelationsAndEnums() {
        when(loans.findByAccountNumber(LOAN)).thenReturn(Optional.of(loan()));

        LoanSummaryDto dto = service.getLoanById(LOAN);
        assertThat(dto.getLoanAccountNumber()).isEqualTo(LOAN);
        assertThat(dto.getBorrowerName()).isEqualTo("James Mitchell");
        assertThat(dto.getProductDescription()).isEqualTo("30-Year Fixed Rate Mortgage");
        assertThat(dto.getStatus()).isEqualTo("Active");
        assertThat(dto.getPropertyType()).isEqualTo("Single Family Residence");
        assertThat(dto.getOriginationDate()).isEqualTo("02/05/2019");
        assertThat(dto.getCurrentBalance()).isEqualByComparingTo("-12.50");
        assertThat(dto.getInterestRate()).isEqualByComparingTo("4.750");
        assertThat(dto.getPropertyAddress()).isEqualTo("742 Elm Street, Springfield, IL 62701");
    }

    @Test
    void mapsBorrowerByExternalIdWithMiddleInitialAndLoans() {
        Borrower b = borrower();
        when(borrowers.findByExternalId("B-10001")).thenReturn(Optional.of(b));
        when(loans.findByBorrowerId(1L)).thenReturn(List.of(loan()));

        BorrowerDto dto = service.getBorrowerById("B-10001");
        assertThat(dto.getId()).isEqualTo("B-10001");
        assertThat(dto.getFullName()).isEqualTo("James R. Mitchell");
        assertThat(dto.getCreditScore()).isEqualTo(745);
        assertThat(dto.getLoans()).extracting(LoanSummaryDto::getLoanAccountNumber).containsExactly(LOAN);
    }

    @Test
    void borrowerWithoutMiddleInitial() {
        Borrower b = borrower();
        b.setMiddleInitial(null);
        when(borrowers.findByExternalId("B-10001")).thenReturn(Optional.of(b));

        assertThat(service.getBorrowerById("B-10001").getFullName()).isEqualTo("James Mitchell");
    }

    @Test
    void mapsPaymentWithLegacySequenceNumberAndDisplayNames() {
        Payment p = payment(7, "PMT-2025120001", LocalDate.of(2025, 12, 1), PaymentType.EXTRA);
        p.setStatus(PaymentStatus.NSF);
        p.setTotalAmount(new BigDecimal("-1000.00"));
        p.setLateFee(null);
        PaymentDto dto = onlyPayment(p);

        assertThat(dto.getPaymentId()).isEqualTo("PMT-2025120001");
        assertThat(dto.getLoanAccountNumber()).isEqualTo(LOAN);
        assertThat(dto.getPaymentDate()).isEqualTo("12/01/2025");
        assertThat(dto.getType()).isEqualTo("Extra");
        assertThat(dto.getStatus()).isEqualTo("Non-Sufficient Funds");
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("-1000.00");
        assertThat(dto.getPrincipalAmount()).isEqualByComparingTo("0");
        assertThat(dto.getLateFee()).isEqualByComparingTo("0");
    }

    @Test
    void nativePaymentWithoutLegacySequenceNumberUsesSurrogateId() {
        assertThat(onlyPayment(payment(42, null, LocalDate.of(2025, 12, 1), PaymentType.REGULAR)).getPaymentId())
                .isEqualTo("42");
    }

    @Test
    void unknownIdsThrowNotFound() {
        assertThatThrownBy(() -> service.getLoanById("LN-0000-00000"))
                .isInstanceOf(ResourceNotFoundException.class).hasMessage("Loan not found: LN-0000-00000");
        assertThatThrownBy(() -> service.getBorrowerById("B-99999"))
                .isInstanceOf(ResourceNotFoundException.class).hasMessage("Borrower not found: B-99999");
    }

    private PaymentDto onlyPayment(Payment payment) {
        when(payments.findByLoanAccountAccountNumberOrderByPaymentDateDesc(LOAN)).thenReturn(List.of(payment));
        List<PaymentDto> result = service.getPaymentsByLoan(LOAN);
        assertThat(result).hasSize(1);
        return result.get(0);
    }
}
