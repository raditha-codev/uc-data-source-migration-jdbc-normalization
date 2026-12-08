package com.workshop.loanservice;

import com.workshop.loanservice.domain.LoanStatus;
import com.workshop.loanservice.domain.PaymentStatus;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.domain.PropertyType;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;

import java.math.BigDecimal;
import java.time.LocalDate;

/** In-memory modern entities for LoanService unit tests. */
final class ModernEntityFixtures {

    static final String LOAN = "LN-2019-00142";

    private ModernEntityFixtures() {
    }

    static Borrower borrower() {
        Borrower b = new Borrower();
        b.setId(1L);
        b.setExternalId("B-10001");
        b.setFirstName("James");
        b.setMiddleInitial("R");
        b.setLastName("Mitchell");
        b.setCreditScore(745);
        return b;
    }

    static LoanAccount loan() {
        LoanProduct product = new LoanProduct();
        product.setId(1L);
        product.setCode("FXD30");
        product.setName("30-Year Fixed Rate Mortgage");

        LoanAccount a = new LoanAccount();
        a.setId(1L);
        a.setAccountNumber(LOAN);
        a.setBorrower(borrower());
        a.setProduct(product);
        a.setOriginalAmount(new BigDecimal("285000.00"));
        a.setCurrentBalance(new BigDecimal("-12.50"));
        a.setInterestRate(new BigDecimal("4.750"));
        a.setMonthlyPayment(new BigDecimal("1487.02"));
        a.setOriginationDate(LocalDate.of(2019, 2, 5));
        a.setStatus(LoanStatus.ACTIVE);
        a.setPropertyType(PropertyType.SINGLE_FAMILY);
        a.setPropertyAddress("742 Elm Street");
        a.setPropertyCity("Springfield");
        a.setPropertyState("IL");
        a.setPropertyZip("62701");
        return a;
    }

    static Payment payment(long id, String legacySeqNbr, LocalDate date, PaymentType type) {
        Payment p = new Payment();
        p.setId(id);
        p.setLegacySeqNbr(legacySeqNbr);
        p.setLoanAccount(loan());
        p.setPaymentDate(date);
        p.setTotalAmount(new BigDecimal("1000.00"));
        p.setType(type);
        p.setStatus(PaymentStatus.POSTED);
        return p;
    }
}
