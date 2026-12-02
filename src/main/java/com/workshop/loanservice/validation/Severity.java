package com.workshop.loanservice.validation;

/**
 * ERROR: the value breaks the migration or a key/domain/referential constraint.
 * WARNING: the value migrates but contradicts a business rule or looks suspicious.
 * INFO: an observation (e.g. missing optional field); never reduces a score.
 */
public enum Severity {
    ERROR,
    WARNING,
    INFO
}
