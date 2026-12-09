package com.workshop.loanservice;

import com.workshop.loanservice.dto.PagedResponse;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.exception.InvalidRequestException;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.workshop.loanservice.ModernEntityFixtures.LOAN;
import static com.workshop.loanservice.ModernEntityFixtures.loan;
import static com.workshop.loanservice.ModernEntityFixtures.payment;
import static com.workshop.loanservice.domain.PaymentType.EXTRA;
import static com.workshop.loanservice.domain.PaymentType.PARTIAL;
import static com.workshop.loanservice.domain.PaymentType.PREPAYMENT;
import static com.workshop.loanservice.domain.PaymentType.REGULAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoanServicePaymentHistoryTest {

    private final LoanAccountRepository loans = mock(LoanAccountRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private LoanService service;

    @BeforeEach
    void setUp() {
        service = new LoanService(mock(BorrowerRepository.class), loans, payments);
        LoanAccount loan = loan();
        when(loans.findByAccountNumber(LOAN)).thenReturn(Optional.of(loan));
        when(payments.findByLoanAccountId(loan.getId())).thenReturn(List.of(
                payment(1, "P-1", LocalDate.of(2025, 11, 15), REGULAR),
                payment(2, "P-2", LocalDate.of(2024, 12, 1), EXTRA),
                payment(4, "P-4", LocalDate.of(2025, 2, 1), PARTIAL),
                payment(5, "P-5", LocalDate.of(2025, 2, 1), REGULAR),
                payment(6, "P-6", LocalDate.of(2026, 1, 1), PREPAYMENT),
                payment(7, "P-7", LocalDate.of(2025, 3, 1), EXTRA)));
    }

    @Test
    void sortsNewestFirstWithTiesByLegacySequenceNumber() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, null, 0, 20)))
                .containsExactly("P-6", "P-1", "P-7", "P-5", "P-4", "P-2");
    }

    @Test
    void tiesWithoutLegacySequenceNumberBreakBySurrogateIdDescending() {
        when(payments.findByLoanAccountId(1L)).thenReturn(List.of(
                payment(10, null, LocalDate.of(2025, 1, 1), REGULAR),
                payment(12, null, LocalDate.of(2025, 1, 1), REGULAR),
                payment(11, null, LocalDate.of(2025, 1, 1), REGULAR)));
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, null, 0, 20))).containsExactly("12", "11", "10");
    }

    @Test
    void computesPageMetadata() {
        PagedResponse<PaymentDto> page = service.getPaymentHistory(LOAN, null, null, null, 1, 4);
        assertThat(ids(page)).containsExactly("P-4", "P-2");
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(4);
        assertThat(page.totalElements()).isEqualTo(6);
        assertThat(page.totalPages()).isEqualTo(2);
    }

    @Test
    void handlesPageOffsetsBeyondIntRange() {
        PagedResponse<PaymentDto> page = service.getPaymentHistory(LOAN, null, null, null, Integer.MAX_VALUE, 100);
        assertThat(page.content()).isEmpty();
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void dateBoundsAreInclusive() {
        assertThat(ids(service.getPaymentHistory(LOAN, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 11, 15),
                null, 0, 20))).containsExactly("P-1", "P-7", "P-5", "P-4");
    }

    @Test
    void typeAndDateFiltersCombine() {
        assertThat(ids(service.getPaymentHistory(LOAN, LocalDate.of(2025, 1, 1), null, " regular ", 0, 20)))
                .containsExactly("P-1", "P-5");
    }

    @Test
    void typeFilterAcceptsLegacyCodeCaseInsensitive() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, "reg", 0, 20))).containsExactly("P-1", "P-5");
    }

    @Test
    void blankTypeMeansNoTypeFilter() {
        assertThat(service.getPaymentHistory(LOAN, null, null, " ", 0, 20).totalElements()).isEqualTo(6);
    }

    @Test
    void typeFilterAcceptsDisplayName() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, "Extra", 0, 20))).containsExactly("P-7", "P-2");
    }

    @Test
    void unknownLoanThrowsNotFoundWithoutReadingPayments() {
        assertThatThrownBy(() -> service.getPaymentHistory("LN-0000-00000", null, null, null, 0, 20))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Loan not found: LN-0000-00000");
        verify(payments, never()).findByLoanAccountId(anyLong());
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> service.getPaymentHistory(LOAN, null, null, null, -1, 20))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.getPaymentHistory(LOAN, null, null, null, 0, 101))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.getPaymentHistory(LOAN, LocalDate.of(2025, 2, 2),
                LocalDate.of(2025, 2, 1), null, 0, 20))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.getPaymentHistory(LOAN, null, null, "Refund", 0, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageStartingWith("Unknown payment type 'Refund'");
    }

    private static List<String> ids(PagedResponse<PaymentDto> page) {
        return page.content().stream().map(PaymentDto::getPaymentId).toList();
    }
}
