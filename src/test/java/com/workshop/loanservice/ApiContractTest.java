package com.workshop.loanservice;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.ErrorResponse;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
class ApiContractTest {

    private static final Set<String> LOAN_FIELDS = Set.of("loanAccountNumber", "borrowerName", "productDescription",
            "originalAmount", "currentBalance", "interestRate", "monthlyPayment", "status", "originationDate",
            "propertyAddress", "propertyType");
    private static final Set<String> BORROWER_FIELDS = Set.of("id", "fullName", "email", "phone", "city", "state",
            "creditScore", "employmentStatus", "loans");
    private static final Set<String> PAYMENT_FIELDS = Set.of("paymentId", "loanAccountNumber", "paymentDate",
            "totalAmount", "principalAmount", "interestAmount", "escrowAmount", "lateFee", "type", "status");
    private static final Set<String> PAGE_FIELDS = Set.of("content", "page", "size", "totalElements", "totalPages");
    private static final Set<String> ERROR_FIELDS = Set.of("status", "error", "message", "path");

    /** Strict mapper: any field the DTO does not declare fails deserialization. */
    private static final ObjectMapper STRICT = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    @Autowired
    private MockMvc mvc;

    @Test
    void loansListMatchesLoanSummaryDtoShape() throws Exception {
        String body = mvc.perform(get("/api/loans"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].loanAccountNumber").isString())
                .andExpect(jsonPath("$[0].borrowerName").isString())
                .andExpect(jsonPath("$[0].productDescription").isString())
                .andExpect(jsonPath("$[0].originalAmount").isNumber())
                .andExpect(jsonPath("$[0].currentBalance").isNumber())
                .andExpect(jsonPath("$[0].interestRate").isNumber())
                .andExpect(jsonPath("$[0].monthlyPayment").isNumber())
                .andExpect(jsonPath("$[0].status").isString())
                .andExpect(jsonPath("$[0].originationDate").isString())
                .andExpect(jsonPath("$[0].propertyAddress").isString())
                .andExpect(jsonPath("$[0].propertyType").isString())
                .andExpect(jsonPath("$[*].loanAccountNumber", hasItems("LN-2019-00142", "LN-2018-00089")))
                .andReturn().getResponse().getContentAsString();

        assertEveryElementHasExactly(body, LOAN_FIELDS);
        LoanSummaryDto[] loans = STRICT.readValue(body, LoanSummaryDto[].class);
        LoanSummaryDto first = find(loans, "LN-2019-00142");
        assertThat(first.getBorrowerName()).isEqualTo("James Mitchell");
        assertThat(first.getOriginalAmount()).isEqualByComparingTo("285000");
        assertThat(first.getCurrentBalance()).isEqualByComparingTo("271432.56");
        assertThat(first.getInterestRate()).isEqualByComparingTo("4.750");
        assertThat(first.getStatus()).isEqualTo("Active");
        assertThat(first.getOriginationDate()).isEqualTo("02/15/2019");
        assertThat(first.getPropertyType()).isEqualTo("Single Family Residence");
    }

    @Test
    void borrowersListSerializesUnsetLoansAsExplicitNull() throws Exception {
        String body = mvc.perform(get("/api/borrowers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].id").isString())
                .andExpect(jsonPath("$[0].fullName").isString())
                .andExpect(jsonPath("$[0].email").isString())
                .andExpect(jsonPath("$[0].phone").isString())
                .andExpect(jsonPath("$[0].city").isString())
                .andExpect(jsonPath("$[0].state").isString())
                .andExpect(jsonPath("$[0].creditScore").isNumber())
                .andExpect(jsonPath("$[0].employmentStatus").isString())
                // Null fields are serialized as "key": null, not omitted.
                .andExpect(jsonPath("$[0]", hasKey("loans")))
                .andExpect(jsonPath("$[0].loans").value(nullValue()))
                .andReturn().getResponse().getContentAsString();

        assertEveryElementHasExactly(body, BORROWER_FIELDS);
        BorrowerDto[] borrowers = STRICT.readValue(body, BorrowerDto[].class);
        assertThat(borrowers).allSatisfy(b -> assertThat(b.getLoans()).isNull());
        assertThat(borrowers[0].getCreditScore()).isInstanceOf(Integer.class);
    }

    @Test
    void borrowerByIdEmbedsLoansAndOmitsMissingMiddleInitial() throws Exception {
        String body = mvc.perform(get("/api/borrowers/B-10005"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("B-10005"))
                .andExpect(jsonPath("$.fullName").value("Robert Williams"))
                .andExpect(jsonPath("$.creditScore").value(658))
                .andExpect(jsonPath("$.loans").isArray())
                .andExpect(jsonPath("$.loans", hasSize(1)))
                .andExpect(jsonPath("$.loans[0].loanAccountNumber").value("LN-2017-00034"))
                .andExpect(jsonPath("$.loans[0].originalAmount").isNumber())
                .andReturn().getResponse().getContentAsString();

        JsonNode node = STRICT.readTree(body);
        assertThat(fieldNames(node)).isEqualTo(BORROWER_FIELDS);
        assertThat(fieldNames(node.get("loans").get(0))).isEqualTo(LOAN_FIELDS);
        BorrowerDto dto = STRICT.readValue(body, BorrowerDto.class);
        assertThat(dto.getLoans()).extracting(LoanSummaryDto::getBorrowerName).containsExactly("Robert Williams");
    }

    @Test
    void middleInitialIsFormattedWhenPresent() throws Exception {
        mvc.perform(get("/api/borrowers/B-10001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("James R. Mitchell"));
    }

    @Test
    void paymentsForLoanMatchPaymentDtoShape() throws Exception {
        String body = mvc.perform(get("/api/payments/loan/LN-2018-00089"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].paymentId").isString())
                .andExpect(jsonPath("$[0].loanAccountNumber").value("LN-2018-00089"))
                .andExpect(jsonPath("$[0].paymentDate").isString())
                .andExpect(jsonPath("$[0].totalAmount").isNumber())
                .andExpect(jsonPath("$[0].principalAmount").isNumber())
                .andExpect(jsonPath("$[0].interestAmount").isNumber())
                .andExpect(jsonPath("$[0].escrowAmount").isNumber())
                .andExpect(jsonPath("$[0].lateFee").isNumber())
                .andExpect(jsonPath("$[0].type").value("Regular"))
                .andExpect(jsonPath("$[0].status").value("Posted"))
                .andReturn().getResponse().getContentAsString();

        assertEveryElementHasExactly(body, PAYMENT_FIELDS);
        PaymentDto[] payments = STRICT.readValue(body, PaymentDto[].class);
        assertThat(payments).extracting(PaymentDto::getPaymentId).containsExactly("PMT-2025120003", "PMT-2025110003");
        assertThat(payments[1].getLateFee()).isEqualByComparingTo("47.50");
        assertThat(payments[1].getTotalAmount()).isEqualByComparingTo(new BigDecimal("1077.05"));
    }

    @Test
    void loanPaymentsRouteWrapsSamePaymentsInPage() throws Exception {
        String documented = mvc.perform(get("/api/payments/loan/LN-2019-00142"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String body = mvc.perform(get("/api/loans/LN-2019-00142/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andReturn().getResponse().getContentAsString();

        JsonNode page = STRICT.readTree(body);
        assertThat(fieldNames(page)).isEqualTo(PAGE_FIELDS);
        assertThat(page.get("content")).isEqualTo(STRICT.readTree(documented));
    }

    @Test
    void paymentsForNonexistentLoan() throws Exception {
        mvc.perform(get("/api/payments/loan/LN-0000-00000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$", hasSize(0)));
        String body = mvc.perform(get("/api/loans/LN-0000-00000/payments"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Loan not found: LN-0000-00000"))
                .andExpect(jsonPath("$.path").value("/api/loans/LN-0000-00000/payments"))
                .andReturn().getResponse().getContentAsString();
        assertThat(fieldNames(STRICT.readTree(body))).isEqualTo(ERROR_FIELDS);
    }

    @Test
    void unknownBorrowerReturns404WithErrorShape() throws Exception {
        String body = mvc.perform(get("/api/borrowers/B-99999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Borrower not found: B-99999"))
                .andExpect(jsonPath("$.path").value("/api/borrowers/B-99999"))
                .andReturn().getResponse().getContentAsString();

        assertThat(fieldNames(STRICT.readTree(body))).isEqualTo(ERROR_FIELDS);
        assertThat(STRICT.readValue(body, ErrorResponse.class).status()).isEqualTo(404);
    }

    @Test
    void unknownLoanReturns404WithErrorShape() throws Exception {
        mvc.perform(get("/api/loans/LN-0000-00000"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Loan not found: LN-0000-00000"))
                .andExpect(jsonPath("$.path").value("/api/loans/LN-0000-00000"));
    }

    @Test
    void dataQualityReportEndpointReturnsScoredTables() throws Exception {
        mvc.perform(get("/api/data-quality/report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallScore").value(90.0))
                .andExpect(jsonPath("$.totalRecords").value(25))
                .andExpect(jsonPath("$.violationCounts.ERROR").value(2))
                .andExpect(jsonPath("$.violationCounts.WARNING").value(15))
                .andExpect(jsonPath("$.violationCounts.INFO").value(13))
                .andExpect(jsonPath("$.tables[*].score").value(contains(90.0, 100.0, 82.0, 89.0)))
                .andExpect(jsonPath("$.tables[*].table")
                        .value(contains("CDW_BORR_MSTR", "CDW_LN_PROD", "CDW_LN_ACCT", "CDW_PMT_HIST")))
                .andExpect(jsonPath("$.tables[0].records[0].recordId").isString())
                .andExpect(jsonPath("$.tables[0].violations[0].severity").isString());
    }

    private static void assertEveryElementHasExactly(String jsonArray, Set<String> fields) throws Exception {
        JsonNode array = STRICT.readTree(jsonArray);
        assertThat(array.isArray()).isTrue();
        array.forEach(element -> assertThat(fieldNames(element)).isEqualTo(fields));
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new LinkedHashSet<>();
        Iterator<String> it = node.fieldNames();
        it.forEachRemaining(names::add);
        return names;
    }

    private static LoanSummaryDto find(LoanSummaryDto[] loans, String id) {
        for (LoanSummaryDto loan : loans) {
            if (id.equals(loan.getLoanAccountNumber())) {
                return loan;
            }
        }
        throw new AssertionError("loan " + id + " not in response");
    }
}
