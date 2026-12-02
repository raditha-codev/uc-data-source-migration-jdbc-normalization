package com.workshop.loanservice.dto;

import com.workshop.loanservice.validation.Severity;

import java.util.List;
import java.util.Map;

/**
 * @param overallScore record-weighted mean of every record score (0-100); 100.0 when there are no records
 */
public record DataQualityReport(double overallScore,
                                int totalRecords,
                                Map<Severity, Long> violationCounts,
                                List<TableQualityReport> tables) {
}
