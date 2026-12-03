package com.workshop.loanservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class FlywayMigrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void appliesAllMigrationsSuccessfully() {
        List<String> applied = jdbcTemplate.queryForList(
                "SELECT \"version\" FROM \"flyway_schema_history\" WHERE \"success\" AND \"version\" IS NOT NULL "
                        + "ORDER BY \"installed_rank\"", String.class);

        assertThat(applied).containsExactly("1", "2", "3");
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
}
