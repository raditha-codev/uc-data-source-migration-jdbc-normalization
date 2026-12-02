package com.workshop.loanservice;

import com.workshop.loanservice.dto.DataQualityReport;
import com.workshop.loanservice.dto.RecordQualityScore;
import com.workshop.loanservice.dto.TableQualityReport;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.service.DataQualityReportService;
import com.workshop.loanservice.validation.BorrowerValidator;
import com.workshop.loanservice.validation.Severity;
import com.workshop.loanservice.validation.TableValidationResult;
import com.workshop.loanservice.validation.ValidationRule;
import com.workshop.loanservice.validation.ValidationViolation;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static com.workshop.loanservice.DataQualityValidationTest.borrower;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DataQualityReportServiceTest {

    @Test
    void recordMissingOnlyOptionalFieldsScores100() {
        LegacyBorrower b = borrower("B-1");
        b.setMiddleInitial(null);
        b.setAddressLine2("   ");
        b.setEmail("");
        DataQualityReport report = reportFor(b);

        RecordQualityScore score = report.tables().get(0).records().get(0);
        assertThat(score.infos()).isEqualTo(3);
        assertThat(score.score()).isEqualTo(100.0);
        assertThat(report.overallScore()).isEqualTo(100.0);
    }

    @Test
    void missingRequiredFieldScoresLowerThanAnyWarningsOnlyRecord() {
        LegacyBorrower missingRequired = borrower("B-1");
        missingRequired.setLastName(" ");
        LegacyBorrower manyWarnings = borrower("B-2");
        manyWarnings.setSsnEncrypted("ENC_XXX_002");
        manyWarnings.setEmail("no-at-sign");
        manyWarnings.setStatusCode("act");
        manyWarnings.setStateCode("il");
        manyWarnings.setAnnualIncome("-5,000");

        List<RecordQualityScore> records = reportFor(missingRequired, manyWarnings).tables().get(0).records();
        RecordQualityScore error = records.get(0);
        RecordQualityScore warnings = records.get(1);
        assertThat(error.errors()).isEqualTo(1);
        assertThat(warnings.errors()).isZero();
        assertThat(warnings.warnings()).isEqualTo(5);
        assertThat(error.score()).isEqualTo(50.0);
        assertThat(warnings.score()).isEqualTo(60.0);
        assertThat(error.score()).isLessThan(warnings.score());
    }

    @Test
    void severityWeighting() {
        assertThat(score()).isEqualTo(100.0);
        assertThat(score(Severity.INFO, Severity.INFO, Severity.INFO)).isEqualTo(100.0);
        assertThat(score(Severity.WARNING)).isEqualTo(90.0);
        assertThat(score(Severity.WARNING, Severity.WARNING)).isEqualTo(80.0);
        assertThat(score(Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.WARNING, Severity.WARNING,
                Severity.WARNING)).isEqualTo(60.0);
        assertThat(score(Severity.ERROR)).isEqualTo(50.0);
        assertThat(score(Severity.ERROR, Severity.WARNING)).isEqualTo(40.0);
        assertThat(score(Severity.ERROR, Severity.ERROR)).isEqualTo(25.0);
        assertThat(score(Severity.ERROR, Severity.ERROR, Severity.ERROR)).isEqualTo(0.0);
        assertThat(score(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING)).isEqualTo(0.0);
    }

    @Test
    void perTableAndOverallAggregation() {
        ValidationRule tableA = rule("A", List.of("a1", "a2"),
                v("A", "a1", Severity.ERROR),
                v("A", "a2", Severity.WARNING),
                v("A", "a2", Severity.INFO));
        ValidationRule tableB = rule("B", List.of("b1", "b2", "b3", "b4"),
                v("B", "b1", Severity.WARNING),
                v("B", "b1", Severity.WARNING));

        DataQualityReport report = new DataQualityReportService(List.of(tableA, tableB)).generateReport();

        TableQualityReport a = report.tables().get(0);
        TableQualityReport b = report.tables().get(1);
        assertThat(a.score()).isEqualTo(70.0);           // (50 + 90) / 2
        assertThat(b.score()).isEqualTo(95.0);           // (80 + 100 + 100 + 100) / 4
        assertThat(report.overallScore()).isEqualTo(86.67); // (50 + 90 + 80 + 300) / 6, record-weighted
        assertThat(report.totalRecords()).isEqualTo(6);
        assertThat(a.violationCounts()).containsEntry(Severity.ERROR, 1L).containsEntry(Severity.WARNING, 1L)
                .containsEntry(Severity.INFO, 1L);
        assertThat(report.violationCounts()).containsEntry(Severity.ERROR, 1L).containsEntry(Severity.WARNING, 3L)
                .containsEntry(Severity.INFO, 1L);
    }

    @Test
    void unusableAndDuplicateIdsAreScoredByRowNumber() {
        LegacyBorrower good = borrower("B-1");
        LegacyBorrower duplicateA = borrower("B-2");
        LegacyBorrower duplicateB = borrower("B-2 ");
        LegacyBorrower blankId = borrower("   ");
        LegacyBorrower nullId = borrower(null);

        TableQualityReport table = reportFor(good, duplicateA, duplicateB, blankId, nullId).tables().get(0);

        assertThat(table.recordCount()).isEqualTo(5);
        assertThat(table.records()).extracting(RecordQualityScore::recordId)
                .containsExactly("B-1", "row:2", "row:3", "row:4", "row:5");
        assertThat(table.records()).extracting(RecordQualityScore::score)
                .containsExactly(100.0, 50.0, 50.0, 50.0, 50.0);
        assertThat(table.violations()).filteredOn(v -> v.severity() == Severity.ERROR)
                .extracting(ValidationViolation::recordId)
                .containsExactlyInAnyOrder("row:2", "row:3", "row:4", "row:5");
        assertThat(table.score()).isEqualTo(60.0);
    }

    @Test
    void violationForUnlistedRecordIsStillScored() {
        ValidationRule rule = rule("A", List.of("a1"), v("A", "row:9", Severity.ERROR));
        TableQualityReport table = new DataQualityReportService(List.of(rule)).generateReport().tables().get(0);
        assertThat(table.records()).extracting(RecordQualityScore::recordId).containsExactly("a1", "row:9");
        assertThat(table.score()).isEqualTo(75.0);
    }

    @Test
    void emptyTablesProduceDefinedReport() {
        ValidationRule empty = rule("EMPTY", List.of());
        DataQualityReport report = new DataQualityReportService(List.of(empty)).generateReport();

        TableQualityReport table = report.tables().get(0);
        assertThat(table.recordCount()).isZero();
        assertThat(table.score()).isEqualTo(100.0);
        assertThat(table.records()).isEmpty();
        assertThat(table.violationCounts()).containsOnlyKeys(Severity.values()).allSatisfy((s, n) -> assertThat(n).isZero());
        assertThat(report.overallScore()).isEqualTo(100.0);
        assertThat(report.totalRecords()).isZero();
        assertThat(Double.isNaN(report.overallScore())).isFalse();
    }

    @Test
    void emptyTableDoesNotDiluteOverallScore() {
        ValidationRule empty = rule("EMPTY", List.of());
        ValidationRule one = rule("ONE", List.of("x"), v("ONE", "x", Severity.ERROR));
        DataQualityReport report = new DataQualityReportService(List.of(empty, one)).generateReport();
        assertThat(report.overallScore()).isEqualTo(50.0);
    }

    @Test
    void noRulesProduceDefinedReport() {
        DataQualityReport report = new DataQualityReportService(List.of()).generateReport();
        assertThat(report.tables()).isEmpty();
        assertThat(report.overallScore()).isEqualTo(100.0);
    }

    private static double score(Severity... severities) {
        ValidationViolation[] violations = Arrays.stream(severities).map(s -> v("T", "r", s))
                .toArray(ValidationViolation[]::new);
        return new DataQualityReportService(List.of(rule("T", List.of("r"), violations)))
                .generateReport().tables().get(0).records().get(0).score();
    }

    private static DataQualityReport reportFor(LegacyBorrower... borrowers) {
        LegacyBorrowerRepository repository = mock(LegacyBorrowerRepository.class);
        when(repository.findAll()).thenReturn(List.of(borrowers));
        return new DataQualityReportService(List.of(new BorrowerValidator(repository))).generateReport();
    }

    private static ValidationRule rule(String table, List<String> ids, ValidationViolation... violations) {
        return new ValidationRule() {
            @Override
            public String table() {
                return table;
            }

            @Override
            public TableValidationResult validate() {
                return new TableValidationResult(table, ids, List.of(violations));
            }
        };
    }

    private static ValidationViolation v(String table, String id, Severity severity) {
        return new ValidationViolation(table, id, "TEST_RULE", "synthetic", severity);
    }
}
