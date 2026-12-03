package com.workshop.loanservice;

import com.workshop.loanservice.dto.PagedResponse;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.exception.InvalidRequestException;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoanServicePaymentHistoryTest {

    private static final String LOAN = "LN-2019-00142";

    private final LegacyLoanAccountRepository loans = mock(LegacyLoanAccountRepository.class);
    private final LegacyPaymentRepository payments = mock(LegacyPaymentRepository.class);
    private LoanService service;

    @BeforeEach
    void setUp() {
        service = new LoanService(mock(LegacyBorrowerRepository.class), loans,
                mock(LegacyLoanProductRepository.class), payments);
        when(loans.existsById(LOAN)).thenReturn(true);
        when(payments.findByLoanAccountNumber(LOAN)).thenReturn(List.of(
                payment("P-1", "11/15/2025", "REG"),
                payment("P-2", "12/01/2024", "EXT"),
                payment("P-3", "", "REG"),
                payment("P-4", "02/01/2025", "PRT"),
                payment("P-5", "02/01/2025", "REG"),
                payment("P-6", "01/01/2026", "PRE"),
                payment("P-7", "03/01/2025", " ext "),
                payment("P-8", "03/02/2025", null)));
    }

    @Test
    void sortsByParsedDateNotLegacyStringWithTiesByIdAndBlankDatesLast() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, null, 0, 20)))
                .containsExactly("P-6", "P-1", "P-8", "P-7", "P-5", "P-4", "P-2", "P-3");
    }

    @Test
    void computesPageMetadata() {
        PagedResponse<PaymentDto> page = service.getPaymentHistory(LOAN, null, null, null, 1, 3);
        assertThat(ids(page)).containsExactly("P-7", "P-5", "P-4");
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(3);
        assertThat(page.totalElements()).isEqualTo(8);
        assertThat(page.totalPages()).isEqualTo(3);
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
                null, 0, 20))).containsExactly("P-1", "P-8", "P-7", "P-5", "P-4");
    }

    @Test
    void typeAndDateFiltersCombine() {
        assertThat(ids(service.getPaymentHistory(LOAN, LocalDate.of(2025, 1, 1), null, " regular ", 0, 20)))
                .containsExactly("P-1", "P-5");
    }

    @Test
    void typeFilterAloneKeepsRowsWithBlankDates() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, "reg", 0, 20)))
                .containsExactly("P-1", "P-5", "P-3");
    }

    @Test
    void blankTypeMeansNoTypeFilter() {
        assertThat(service.getPaymentHistory(LOAN, null, null, " ", 0, 20).totalElements()).isEqualTo(8);
    }

    @Test
    void typeFilterMatchesNonCanonicalStoredCodesAndSkipsNullCodes() {
        assertThat(ids(service.getPaymentHistory(LOAN, null, null, "Extra", 0, 20)))
                .containsExactly("P-7", "P-2");
    }

    @Test
    void unknownLoanThrowsNotFoundWithoutReadingPayments() {
        assertThatThrownBy(() -> service.getPaymentHistory("LN-0000-00000", null, null, null, 0, 20))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Loan not found: LN-0000-00000");
        verify(payments, never()).findByLoanAccountNumber("LN-0000-00000");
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

    private static LegacyPayment payment(String id, String date, String type) {
        LegacyPayment p = new LegacyPayment();
        p.setPaymentSequenceNumber(id);
        p.setLoanAccountNumber(LOAN);
        p.setPaymentDate(date);
        p.setTotalAmount("1,000.00");
        p.setTypeCode(type);
        p.setStatusCode("PST");
        return p;
    }
}
