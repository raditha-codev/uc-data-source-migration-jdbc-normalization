package com.workshop.loanservice.validation;

/**
 * The full rule set for one legacy table. Implementations load the table through
 * the Legacy*Repository beans and report every record plus its violations.
 */
public interface ValidationRule {

    String table();

    TableValidationResult validate();
}
