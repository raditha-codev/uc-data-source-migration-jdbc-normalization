package com.workshop.loanservice.controller;

import com.workshop.loanservice.dto.DataQualityReport;
import com.workshop.loanservice.service.DataQualityReportService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/data-quality")
public class DataQualityController {

    private final DataQualityReportService reportService;

    public DataQualityController(DataQualityReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/report")
    public DataQualityReport getReport() {
        return reportService.generateReport();
    }
}
