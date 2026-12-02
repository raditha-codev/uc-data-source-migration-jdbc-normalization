package com.workshop.loanservice.dto;

/**
 * Error body returned when a requested loan or borrower does not exist (404). Other errors use Spring's default body.
 */
public record ErrorResponse(int status, String error, String message, String path) {
}
