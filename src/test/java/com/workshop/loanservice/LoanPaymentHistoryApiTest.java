package com.workshop.loanservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/loans/{id}/payments against the migrated seed data plus extra modern rows for LN-2019-00142
 * (rolled back after each test so other suites keep the seed counts). Legacy rows with unparseable
 * dates or orphan loan numbers never reach the modern tables; see {@link DataMigrationServiceTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
@Transactional
@Sql(statements = {
        "INSERT INTO payments (legacy_seq_nbr, loan_account_id, payment_date, total_amount, principal_amount, interest_amount, escrow_amount, late_fee, type, status) SELECT 'PMT-2024060001', id, DATE '2024-06-15', 5000.00, 5000.00, 0.00, 0.00, 0.00, 'PREPAYMENT', 'POSTED' FROM loan_accounts WHERE account_number = 'LN-2019-00142'",
        "INSERT INTO payments (legacy_seq_nbr, loan_account_id, payment_date, total_amount, principal_amount, interest_amount, escrow_amount, late_fee, type, status) SELECT 'PMT-2025010001', id, DATE '2025-01-15', 1487.02, 440.00, 1091.47, 355.55, 0.00, 'REGULAR', 'POSTED' FROM loan_accounts WHERE account_number = 'LN-2019-00142'",
        "INSERT INTO payments (legacy_seq_nbr, loan_account_id, payment_date, total_amount, principal_amount, interest_amount, escrow_amount, late_fee, type, status) SELECT 'PMT-2025030001', id, DATE '2025-03-10', 500.00, 500.00, 0.00, 0.00, 0.00, 'EXTRA', 'POSTED' FROM loan_accounts WHERE account_number = 'LN-2019-00142'",
        "INSERT INTO payments (legacy_seq_nbr, loan_account_id, payment_date, total_amount, principal_amount, interest_amount, escrow_amount, late_fee, type, status) SELECT 'PMT-2025070001', id, DATE '2025-07-15', 700.00, 300.00, 400.00, 0.00, 0.00, 'PARTIAL', 'POSTED' FROM loan_accounts WHERE account_number = 'LN-2019-00142'"
})
class LoanPaymentHistoryApiTest {

    private static final String URL = "/api/loans/LN-2019-00142/payments";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void paymentHistoryTableIsIndexedByLoanAccount() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEX_COLUMNS"
                + " WHERE TABLE_NAME = 'PAYMENTS' AND COLUMN_NAME = 'LOAN_ACCOUNT_ID' AND ORDINAL_POSITION = 1",
                Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void returnsAllPaymentsNewestFirstAcrossYears() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[*].paymentId").value(contains(
                        "PMT-2025120001", "PMT-2025110001", "PMT-2025070001", "PMT-2025030001",
                        "PMT-2025010001", "PMT-2024060001")));
    }

    @Test
    void paginatesWithPageAndSize() throws Exception {
        mvc.perform(get(URL).param("page", "1").param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[*].paymentId").value(contains(
                        "PMT-2025030001", "PMT-2025010001", "PMT-2024060001")));
        mvc.perform(get(URL).param("page", "1").param("size", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].paymentId").value(contains("PMT-2025010001", "PMT-2024060001")));
    }

    @Test
    void pageBeyondLastReturnsEmptyContent() throws Exception {
        mvc.perform(get(URL).param("page", "5").param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void filtersByInclusiveDateRange() throws Exception {
        mvc.perform(get(URL).param("fromDate", "2025-01-15").param("toDate", "2025-07-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].paymentId").value(contains(
                        "PMT-2025070001", "PMT-2025030001", "PMT-2025010001")));
    }

    @Test
    void filtersByOpenEndedDateRange() throws Exception {
        mvc.perform(get(URL).param("fromDate", "2025-11-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].paymentId").value(contains("PMT-2025120001", "PMT-2025110001")));
        mvc.perform(get(URL).param("toDate", "2024-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].paymentId").value(contains("PMT-2024060001")));
    }

    @Test
    void filtersByPaymentTypeCodeOrNameCaseInsensitive() throws Exception {
        mvc.perform(get(URL).param("type", "EXT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].paymentId").value("PMT-2025030001"))
                .andExpect(jsonPath("$.content[0].type").value("Extra"));
        mvc.perform(get(URL).param("type", "prepayment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].paymentId").value(contains("PMT-2024060001")));
    }

    @Test
    void combinesTypeDateRangeAndPagination() throws Exception {
        mvc.perform(get(URL).param("type", "Regular").param("fromDate", "2025-01-01")
                        .param("toDate", "2025-12-31").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[*].paymentId").value(contains("PMT-2025120001", "PMT-2025110001")));
    }

    @Test
    void existingLoanWithNoMatchesReturnsEmptyPage() throws Exception {
        mvc.perform(get(URL).param("fromDate", "2030-01-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void unknownLoanReturns404() throws Exception {
        mvc.perform(get("/api/loans/LN-9999-00001/payments"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Loan not found: LN-9999-00001"))
                .andExpect(jsonPath("$.path").value("/api/loans/LN-9999-00001/payments"));
    }

    @Test
    void loanIdMatchIsCaseSensitive() throws Exception {
        mvc.perform(get("/api/loans/ln-2019-00142/payments"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Loan not found: ln-2019-00142"));
    }

    @Test
    void rejectsMalformedDate() throws Exception {
        expectBadRequest(get(URL).param("fromDate", "12/01/2025"),
                "Invalid value '12/01/2025' for parameter 'fromDate'");
        expectBadRequest(get(URL).param("toDate", "2025-02-30"),
                "Invalid value '2025-02-30' for parameter 'toDate'");
    }

    @Test
    void rejectsInvertedDateRange() throws Exception {
        expectBadRequest(get(URL).param("fromDate", "2025-12-01").param("toDate", "2025-01-01"),
                "fromDate must not be after toDate");
    }

    @Test
    void rejectsUnknownPaymentType() throws Exception {
        expectBadRequest(get(URL).param("type", "BOGUS"),
                "Unknown payment type 'BOGUS'; expected one of [REG, EXT, PRT, PRE] or "
                        + "[Regular, Extra, Partial, Prepayment]");
    }

    @Test
    void rejectsInvalidPagination() throws Exception {
        expectBadRequest(get(URL).param("page", "-1"), "page must be >= 0");
        expectBadRequest(get(URL).param("size", "0"), "size must be between 1 and 100");
        expectBadRequest(get(URL).param("size", "101"), "size must be between 1 and 100");
        expectBadRequest(get(URL).param("page", "abc"), "Invalid value 'abc' for parameter 'page'");
    }

    @Test
    void validatesParametersBeforeLoanLookup() throws Exception {
        mvc.perform(get("/api/loans/LN-0000-00000/payments").param("size", "0"))
                .andExpect(status().isBadRequest());
    }

    private void expectBadRequest(MockHttpServletRequestBuilder request, String message) throws Exception {
        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value(message))
                .andExpect(jsonPath("$.path").value(URL));
    }
}
