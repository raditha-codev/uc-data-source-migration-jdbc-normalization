package com.workshop.loanservice.validation;

/**
 * One rule violation on one legacy record. {@code recordId} is the record's trimmed
 * primary key, or {@code row:<n>} (1-based) when the key is blank or duplicated.
 */
public record ValidationViolation(String table, String recordId, String rule, String message, Severity severity) {
}
