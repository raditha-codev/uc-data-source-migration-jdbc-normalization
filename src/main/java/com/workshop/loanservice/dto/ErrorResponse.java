package com.workshop.loanservice.dto;

/**
 * Error body returned by every API endpoint for 4xx responses.
 */
public record ErrorResponse(int status, String error, String message, String path) {
}
