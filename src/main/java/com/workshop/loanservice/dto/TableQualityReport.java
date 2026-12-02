package com.workshop.loanservice.dto;

import com.workshop.loanservice.validation.Severity;
import com.workshop.loanservice.validation.ValidationViolation;

import java.util.List;
import java.util.Map;

/**
 * @param score mean of the table's record scores (0-100); 100.0 for an empty table
 */
public record TableQualityReport(String table,
                                 int recordCount,
                                 double score,
                                 Map<Severity, Long> violationCounts,
                                 List<RecordQualityScore> records,
                                 List<ValidationViolation> violations) {
}
