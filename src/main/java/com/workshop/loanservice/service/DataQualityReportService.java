package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.DataQualityReport;
import com.workshop.loanservice.dto.RecordQualityScore;
import com.workshop.loanservice.dto.TableQualityReport;
import com.workshop.loanservice.validation.Severity;
import com.workshop.loanservice.validation.TableValidationResult;
import com.workshop.loanservice.validation.ValidationRule;
import com.workshop.loanservice.validation.ValidationViolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs every {@link ValidationRule} and scores each record from 0 to 100.
 *
 * <p>Record score = 100 - error penalty - warning penalty, floored at 0:
 * <ul>
 *   <li>ERROR: the first costs {@value #FIRST_ERROR_PENALTY}, each further one {@value #ADDITIONAL_ERROR_PENALTY};</li>
 *   <li>WARNING: {@value #WARNING_PENALTY} each, capped at {@value #MAX_WARNING_PENALTY}, so a warnings-only record
 *       (at least 60) always outscores a record with any error (at most 50);</li>
 *   <li>INFO: no penalty. Missing optional fields are INFO, so they never lower a score.</li>
 * </ul>
 * Table score = mean of its record scores; overall score = mean over all records of all tables.
 * Both are 100.0 when there are no records.
 */
@Service
public class DataQualityReportService {

    static final double PERFECT_SCORE = 100.0;
    static final double FIRST_ERROR_PENALTY = 50.0;
    static final double ADDITIONAL_ERROR_PENALTY = 25.0;
    static final double WARNING_PENALTY = 10.0;
    static final double MAX_WARNING_PENALTY = 40.0;

    private final List<ValidationRule> rules;

    public DataQualityReportService(List<ValidationRule> rules) {
        this.rules = List.copyOf(rules);
    }

    @Transactional(readOnly = true)
    public DataQualityReport generateReport() {
        List<TableQualityReport> tables = new ArrayList<>();
        for (ValidationRule rule : rules) {
            tables.add(scoreTable(rule.validate()));
        }

        double scoreSum = 0;
        int totalRecords = 0;
        Map<Severity, Long> counts = emptyCounts();
        for (TableQualityReport table : tables) {
            for (RecordQualityScore record : table.records()) {
                scoreSum += record.score();
            }
            totalRecords += table.recordCount();
            table.violationCounts().forEach((severity, n) -> counts.merge(severity, n, Long::sum));
        }
        double overall = totalRecords == 0 ? PERFECT_SCORE : round(scoreSum / totalRecords);
        return new DataQualityReport(overall, totalRecords, counts, tables);
    }

    TableQualityReport scoreTable(TableValidationResult result) {
        Map<String, List<ValidationViolation>> byRecord = new LinkedHashMap<>();
        result.recordIds().forEach(id -> byRecord.put(id, new ArrayList<>()));
        // A violation for an id the validator did not list is still scored rather than dropped.
        result.violations().forEach(v -> byRecord.computeIfAbsent(v.recordId(), k -> new ArrayList<>()).add(v));

        List<RecordQualityScore> records = new ArrayList<>();
        double sum = 0;
        for (Map.Entry<String, List<ValidationViolation>> entry : byRecord.entrySet()) {
            RecordQualityScore score = scoreRecord(entry.getKey(), entry.getValue());
            records.add(score);
            sum += score.score();
        }

        Map<Severity, Long> counts = emptyCounts();
        result.violations().forEach(v -> counts.merge(v.severity(), 1L, Long::sum));

        double tableScore = records.isEmpty() ? PERFECT_SCORE : round(sum / records.size());
        return new TableQualityReport(result.table(), records.size(), tableScore, counts, records, result.violations());
    }

    static RecordQualityScore scoreRecord(String recordId, List<ValidationViolation> violations) {
        int errors = 0;
        int warnings = 0;
        int infos = 0;
        for (ValidationViolation v : violations) {
            switch (v.severity()) {
                case ERROR -> errors++;
                case WARNING -> warnings++;
                case INFO -> infos++;
            }
        }
        return new RecordQualityScore(recordId, score(errors, warnings), errors, warnings, infos);
    }

    static double score(int errors, int warnings) {
        double errorPenalty = errors == 0 ? 0 : FIRST_ERROR_PENALTY + ADDITIONAL_ERROR_PENALTY * (errors - 1);
        double warningPenalty = Math.min(WARNING_PENALTY * warnings, MAX_WARNING_PENALTY);
        return Math.max(0.0, PERFECT_SCORE - errorPenalty - warningPenalty);
    }

    private static Map<Severity, Long> emptyCounts() {
        Map<Severity, Long> counts = new EnumMap<>(Severity.class);
        for (Severity s : Severity.values()) {
            counts.put(s, 0L);
        }
        return counts;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
