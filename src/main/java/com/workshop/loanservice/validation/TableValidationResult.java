package com.workshop.loanservice.validation;

import java.util.List;

/**
 * @param recordIds  one unique key per source row, in row order (see {@link RecordKeys})
 * @param violations every violation found in the table, keyed by those record ids
 */
public record TableValidationResult(String table, List<String> recordIds, List<ValidationViolation> violations) {

    public TableValidationResult {
        recordIds = List.copyOf(recordIds);
        violations = List.copyOf(violations);
    }
}
