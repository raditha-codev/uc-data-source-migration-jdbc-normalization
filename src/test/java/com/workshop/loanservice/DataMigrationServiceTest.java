package com.workshop.loanservice;

import com.workshop.loanservice.domain.BorrowerStatus;
import com.workshop.loanservice.domain.LoanStatus;
import com.workshop.loanservice.domain.PaymentStatus;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.domain.PropertyType;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.DataMigrationService;
import com.workshop.loanservice.service.DataMigrationService.MigrationSummary;
import com.workshop.loanservice.service.DataMigrationService.TableResult;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** The startup migration (migration.enabled=true) against the seed data, and its skip rules. */
@SpringBootTest
@AutoConfigureTestDatabase
@Transactional
class DataMigrationServiceTest {

    @Autowired
    private DataMigrationService migration;
    @Autowired
    private BorrowerRepository borrowers;
    @Autowired
    private LoanProductRepository products;
    @Autowired
    private LoanAccountRepository accounts;
    @Autowired
    private PaymentRepository payments;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager em;

    @Test
    void startupMigratedEverySeedRow() {
        assertThat(borrowers.count()).isEqualTo(count("CDW_BORR_MSTR")).isEqualTo(5);
        assertThat(products.count()).isEqualTo(count("CDW_LN_PROD")).isEqualTo(5);
        assertThat(accounts.count()).isEqualTo(count("CDW_LN_ACCT")).isEqualTo(5);
        assertThat(payments.count()).isEqualTo(count("CDW_PMT_HIST")).isEqualTo(10);
    }

    @Test
    void convertsLegacyStringsToTypedColumns() {
        Borrower b = borrowers.findByExternalId("B-10001").orElseThrow();
        assertThat(b.getDateOfBirth()).isEqualTo(LocalDate.of(1978, 3, 15));
        assertThat(b.getCreditScore()).isEqualTo(745);
        assertThat(b.getAnnualIncome()).isEqualByComparingTo("92500");
        assertThat(b.getStatus()).isEqualTo(BorrowerStatus.ACTIVE);
        assertThat(b.getCreatedAt()).isEqualTo(LocalDateTime.of(2019, 1, 15, 0, 0));

        LoanProduct p = products.findByCode("FXD30").orElseThrow();
        assertThat(p.getTermMonths()).isEqualTo(360);
        assertThat(p.getMaxAmount()).isEqualByComparingTo("1500000");
        assertThat(p.getActive()).isTrue();
        assertThat(p.getExpirationDate()).isEqualTo(LocalDate.of(2099, 12, 31));

        LoanAccount a = accounts.findByAccountNumber("LN-2019-00142").orElseThrow();
        assertThat(a.getBorrower().getExternalId()).isEqualTo("B-10001");
        assertThat(a.getProduct().getCode()).isEqualTo("FXD30");
        assertThat(a.getCurrentBalance()).isEqualByComparingTo("271432.56");
        assertThat(a.getInterestRate()).isEqualByComparingTo("4.750");
        assertThat(a.getLtvPercent()).isEqualByComparingTo("82.5");
        assertThat(a.getOriginationDate()).isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(a.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(a.getPropertyType()).isEqualTo(PropertyType.SINGLE_FAMILY);

        assertThat(jdbc.queryForObject("SELECT property_type FROM loan_accounts WHERE account_number = 'LN-2019-00142'",
                String.class)).isEqualTo("SINGLE_FAMILY");
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM payments", String.class))
                .allMatch(s -> PaymentStatus.valueOf(s) != null);
    }

    @Test
    void isIdempotent() {
        MigrationSummary summary = migration.migrate();
        assertThat(summary.executed()).isFalse();
        assertThat(payments.count()).isEqualTo(10);
    }

    @Test
    void skipsAndCountsRowsThatCannotBeMigrated() {
        clearModernTables();
        legacy("CDW_BORR_MSTR", "BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_STAT_CD, BORR_DOB_DT",
                "'B-BADSTAT', 'Ann', 'Lee', 'XYZ', NULL",
                "'B-BADDOB', 'Bob', 'Ray', 'ACT', '13/45/1980'",
                "'B-NOLAST', 'Cy', NULL, 'ACT', NULL",
                "'B-OK', ' Dee ', 'Fox', ' ina ', NULL",
                "'B-PAD ', 'Eve', 'Kim', 'ACT', NULL");
        legacy("CDW_LN_PROD", "PROD_CD, PROD_DESC_TXT, PROD_TYP_CD, PROD_TERM_MOS, PROD_RT_TYP, PROD_STAT_CD, PROD_EXP_DT",
                "'BADTERM', 'Bad term', 'FXD', '3x0', 'FIXED', 'ACT', NULL",
                "'INACTIVE', 'Retired', 'FXD', '180', 'FIXED', 'INA', NULL",
                "'OPENEND', 'No expiry', 'FXD', '180', 'FIXED', 'ACT', '99/99/9999'",
                "'YEAR9999', 'No expiry', 'FXD', '180', 'FIXED', 'ACT', '12/31/9999'");
        String acctCols = "LN_ACCT_NBR, BORR_ID, PROD_CD, LN_ORIG_AMT, LN_CURR_BAL, LN_INT_RT, LN_TERM_MOS, "
                + "LN_PMT_AMT, LN_ORIG_DT, LN_MAT_DT, LN_STAT_CD, LN_LTV_PCT, PROP_TYP_CD";
        legacy("CDW_LN_ACCT", acctCols,
                "'LN-OK', 'B-OK', 'INACTIVE', '1,000', '(12.50)', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'act', '80.00', 'cnd'",
                "'LN-ORPHAN', 'B-NONE', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL",
                "'LN-NOPROD', 'B-OK', 'BADTERM', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL",
                "'LN-BIGRATE', 'B-OK', 'INACTIVE', '1,000', '1,000', '123.456', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL",
                "'LN-COMMARATE', 'B-OK', 'INACTIVE', '1,000', '1,000', '5,250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL",
                "'LN-BIGLTV', 'B-OK', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', '1000.00', NULL",
                "'LN-BADPROP', 'B-OK', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, 'XXX'",
                "'LN-BADSTAT', 'B-OK', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ZZZ', NULL, NULL",
                "'LN-PADDED', 'B-OK ', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL",
                "'LN-PADOK', 'B-PAD ', 'INACTIVE', '1,000', '1,000', '5.250', '12', '90', '01/01/2024', '01/01/2025', 'ACT', NULL, NULL");
        String pmtCols = "PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_LATE_FEE, PMT_TYP_CD, PMT_STAT_CD";
        legacy("CDW_PMT_HIST", pmtCols,
                "'PMT-OK', 'LN-OK', '02/01/2024', '(1,000.00)', NULL, ' reg', 'rev '",
                "'PMT-BADDATE', 'LN-OK', '13/45/2025', '90.00', NULL, 'REG', 'PST'",
                "'PMT-ORPHAN', 'LN-NONE', '02/01/2024', '90.00', NULL, 'REG', 'PST'",
                "'PMT-BADTYPE', 'LN-OK', '02/01/2024', '90.00', NULL, 'RFD', 'PST'",
                "'PMT-BADAMT', 'LN-OK', '02/01/2024', '1,23,456.00', NULL, 'REG', 'PST'",
                "'PMT-PADDED', ' LN-OK', '02/01/2024', '90.00', NULL, 'REG', 'PST'");

        MigrationSummary summary = migration.migrate();

        assertThat(summary.executed()).isTrue();
        assertThat(summary.tables()).containsExactly(
                new TableResult("CDW_BORR_MSTR", "borrowers", 7, 3),
                new TableResult("CDW_LN_PROD", "loan_products", 8, 1),
                new TableResult("CDW_LN_ACCT", "loan_accounts", 7, 8),
                new TableResult("CDW_PMT_HIST", "payments", 11, 5));
        assertThat(borrowers.findByExternalId("B-BADSTAT")).isEmpty();
        assertThat(borrowers.findByExternalId("B-OK").orElseThrow())
                .satisfies(b -> assertThat(b.getFirstName()).isEqualTo("Dee"))
                .satisfies(b -> assertThat(b.getStatus()).isEqualTo(BorrowerStatus.INACTIVE));
        assertThat(products.findByCode("INACTIVE").orElseThrow().getActive()).isFalse();
        assertThat(products.findByCode("OPENEND").orElseThrow().getExpirationDate()).isNull();
        assertThat(products.findByCode("YEAR9999").orElseThrow().getExpirationDate()).isNull();

        LoanAccount ok = accounts.findByAccountNumber("LN-OK").orElseThrow();
        assertThat(ok.getCurrentBalance()).isEqualByComparingTo("-12.50");
        assertThat(ok.getPropertyType()).isEqualTo(PropertyType.CONDOMINIUM);
        assertThat(ok.getDelinquencyDays()).isZero();
        assertThat(accounts.existsByAccountNumber("LN-BIGRATE")).isFalse();
        assertThat(accounts.existsByAccountNumber("LN-COMMARATE")).isFalse();
        assertThat(accounts.existsByAccountNumber("LN-PADDED")).as("padded FK is not trimmed onto B-OK").isFalse();
        assertThat(accounts.findByAccountNumber("LN-PADOK").orElseThrow().getBorrower().getExternalId())
                .as("padded key is preserved and links to its padded parent").isEqualTo("B-PAD ");

        assertThat(payments.findByLoanAccountId(ok.getId())).singleElement().satisfies(p -> {
            assertThat(p.getLegacySeqNbr()).isEqualTo("PMT-OK");
            assertThat(p.getTotalAmount()).isEqualByComparingTo("-1000.00");
            assertThat(p.getLateFee()).isEqualByComparingTo("0");
            assertThat(p.getType()).isEqualTo(PaymentType.REGULAR);
            assertThat(p.getStatus()).isEqualTo(PaymentStatus.REVERSED);
        });
    }

    private void clearModernTables() {
        for (String table : new String[] {"loan_payment_history", "payments", "loan_accounts", "loan_products", "borrowers"}) {
            jdbc.update("DELETE FROM " + table);
        }
        em.clear();
    }

    private void legacy(String table, String columns, String... rows) {
        for (String row : rows) {
            jdbc.update("INSERT INTO " + table + " (" + columns + ") VALUES (" + row + ")");
        }
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }
}
