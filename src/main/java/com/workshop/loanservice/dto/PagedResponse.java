package com.workshop.loanservice.dto;

import java.util.List;

/**
 * One page of results; {@code page} is zero-based.
 */
public record PagedResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
}
