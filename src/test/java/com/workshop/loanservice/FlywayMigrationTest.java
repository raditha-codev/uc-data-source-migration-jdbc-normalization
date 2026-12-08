package com.workshop.loanservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class FlywayMigrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void appliesAllMigrationsSuccessfully() {
        List<String> applied = jdbcTemplate.queryForList(
                "SELECT \"version\" FROM \"flyway_schema_history\" WHERE \"success\" AND \"version\" IS NOT NULL "
                        + "ORDER BY \"installed_rank\"", String.class);

        assertThat(applied).containsExactly("1", "2", "3", "4");
    }

    @Test
    void modernTablesCoexistWithLegacyTables() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC'", String.class);

        assertThat(tables).contains(
                "BORROWERS", "LOAN_PRODUCTS", "LOAN_ACCOUNTS", "PAYMENTS", "LOAN_PAYMENT_HISTORY",
                "CDW_BORR_MSTR", "CDW_LN_ACCT", "CDW_LN_PROD", "CDW_PMT_HIST");
    }

    @Test
    void modernTablesHaveAuditColumns() {
        for (String table : List.of("BORROWERS", "LOAN_PRODUCTS", "LOAN_ACCOUNTS", "PAYMENTS", "LOAN_PAYMENT_HISTORY")) {
            List<String> columns = jdbcTemplate.queryForList(
                    "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = ?", String.class, table);

            assertThat(columns).as(table).contains("CREATED_AT", "UPDATED_AT", "CREATED_BY");
        }
    }

    @Test
    void paymentsKeepUniqueLegacySequenceNumber() {
        List<String> columns = jdbcTemplate.queryForList(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'PAYMENTS'", String.class);
        assertThat(columns).contains("LEGACY_SEQ_NBR");
    }

    @Test
    @Transactional
    void legacySequenceNumberIsUniqueButOptional() {
        Map<String, Object> migrated = jdbcTemplate.queryForMap(
                "SELECT loan_account_id, legacy_seq_nbr FROM payments WHERE legacy_seq_nbr IS NOT NULL LIMIT 1");
        String insert = "INSERT INTO payments (loan_account_id, legacy_seq_nbr, payment_date, total_amount, type, status) "
                + "VALUES (?, ?, DATE '2024-02-01', 90, 'REGULAR', 'POSTED')";
        Object loanId = migrated.get("LOAN_ACCOUNT_ID");

        jdbcTemplate.update(insert, loanId, null);
        jdbcTemplate.update(insert, loanId, null);

        assertThatThrownBy(() -> jdbcTemplate.update(insert, loanId, migrated.get("LEGACY_SEQ_NBR")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void paymentHistoryRequiresPaymentFromSameLoan() {
        jdbcTemplate.update("INSERT INTO borrowers (id, external_id, first_name, last_name) VALUES (1001, 'B1', 'Ann', 'Lee')");
        jdbcTemplate.update("INSERT INTO loan_products (id, code, name, type, term_months, rate_type) "
                + "VALUES (1001, 'P1', 'Fixed 30', 'FXD', 360, 'FIXED')");
        for (long loanId : new long[] {1001, 1002}) {
            jdbcTemplate.update("INSERT INTO loan_accounts (id, account_number, borrower_id, product_id, original_amount, "
                    + "current_balance, interest_rate, term_months, monthly_payment, origination_date, maturity_date) "
                    + "VALUES (?, ?, 1001, 1001, 1000, 1000, 5.000, 12, 90, DATE '2024-01-01', DATE '2025-01-01')",
                    loanId, "LN-" + loanId);
        }
        jdbcTemplate.update("INSERT INTO payments (id, loan_account_id, payment_date, total_amount, type, status) "
                + "VALUES (1010, 1001, DATE '2024-02-01', 90, 'REGULAR', 'POSTED')");

        String insertEvent = "INSERT INTO loan_payment_history (loan_account_id, payment_id, event_type) VALUES (?, ?, ?)";
        jdbcTemplate.update(insertEvent, 1001L, 1010L, "POSTED");
        jdbcTemplate.update(insertEvent, 1002L, null, "SCHEDULED");

        assertThatThrownBy(() -> jdbcTemplate.update(insertEvent, 1002L, 1010L, "POSTED"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
