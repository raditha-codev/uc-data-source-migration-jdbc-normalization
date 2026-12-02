package com.workshop.loanservice.dto;

public record RecordQualityScore(String recordId, double score, int errors, int warnings, int infos) {
}
