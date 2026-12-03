package com.workshop.loanservice;

import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoanServiceLegacyTranslationTest {

    private static final String LOAN = "LN-2019-00142";

    private final LegacyLoanAccountRepository loans = mock(LegacyLoanAccountRepository.class);
    private final LegacyLoanProductRepository products = mock(LegacyLoanProductRepository.class);
    private final LegacyPaymentRepository payments = mock(LegacyPaymentRepository.class);
    private final LoanService service =
            new LoanService(mock(LegacyBorrowerRepository.class), loans, products, payments);

    @Test
    void expandsNonCanonicalPaymentCodes() {
        PaymentDto dto = onlyPayment(payment(" ext ", "pst ", "500.00"));
        assertThat(dto.getType()).isEqualTo("Extra");
        assertThat(dto.getStatus()).isEqualTo("Posted");
    }

    @Test
    void typeFilterAndDisplayAgreeForNonCanonicalCodes() {
        when(loans.existsById(LOAN)).thenReturn(true);
        when(payments.findByLoanAccountNumber(LOAN)).thenReturn(List.of(
                payment("EXT", "PST", "1.00"), payment(" ext ", "PST", "2.00")));
        assertThat(service.getPaymentHistory(LOAN, null, null, "Extra", 0, 20).content())
                .extracting(PaymentDto::getType).containsExactly("Extra", "Extra");
    }

    @Test
    void unknownCodesAreReturnedAsStored() {
        PaymentDto dto = onlyPayment(payment(" xyz", "??", "1.00"));
        assertThat(dto.getType()).isEqualTo(" xyz");
        assertThat(dto.getStatus()).isEqualTo("??");
    }

    @Test
    void parsesReversalAmountsInParentheses() {
        PaymentDto dto = onlyPayment(payment("REG", "REV", "(1,000.00)"));
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("-1000.00");
    }

    @Test
    void keepsLenientParsingForAmountsTheStrictParserRejects() {
        PaymentDto dto = onlyPayment(payment("REG", "PST", " 1,23,456.00"));
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("123456.00");
    }

    @Test
    void blankAmountsAreZero() {
        PaymentDto dto = onlyPayment(payment("REG", "PST", " "));
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("0");
        assertThat(dto.getLateFee()).isEqualByComparingTo("0");
    }

    @Test
    void expandsNonCanonicalLoanCodesAndReversalBalances() {
        LegacyLoanAccount acct = new LegacyLoanAccount();
        acct.setLoanAccountNumber(LOAN);
        acct.setProductCode("P1");
        acct.setStatusCode(" act");
        acct.setPropertyType("sfr ");
        acct.setOriginalAmount("285,000");
        acct.setCurrentBalance("(12.50)");
        when(loans.findById(LOAN)).thenReturn(Optional.of(acct));
        when(products.findById(anyString())).thenReturn(Optional.empty());

        LoanSummaryDto dto = service.getLoanById(LOAN);
        assertThat(dto.getStatus()).isEqualTo("Active");
        assertThat(dto.getPropertyType()).isEqualTo("Single Family Residence");
        assertThat(dto.getOriginalAmount()).isEqualByComparingTo("285000");
        assertThat(dto.getCurrentBalance()).isEqualByComparingTo("-12.50");
    }

    private PaymentDto onlyPayment(LegacyPayment payment) {
        when(payments.findByLoanAccountNumberOrderByPaymentDateDesc(LOAN)).thenReturn(List.of(payment));
        List<PaymentDto> result = service.getPaymentsByLoan(LOAN);
        assertThat(result).hasSize(1);
        return result.get(0);
    }

    private static LegacyPayment payment(String type, String status, String amount) {
        LegacyPayment p = new LegacyPayment();
        p.setPaymentSequenceNumber("P-" + amount);
        p.setLoanAccountNumber(LOAN);
        p.setPaymentDate("12/01/2025");
        p.setTotalAmount(amount);
        p.setLateFee(null);
        p.setTypeCode(type);
        p.setStatusCode(status);
        return p;
    }
}
