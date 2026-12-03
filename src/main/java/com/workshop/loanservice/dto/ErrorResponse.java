package com.workshop.loanservice.dto;

/**
 * Error body returned for unknown loans or borrowers (404) and invalid request parameters (400).
 * Other errors use Spring's default body.
 */
public record ErrorResponse(int status, String error, String message, String path) {
}
