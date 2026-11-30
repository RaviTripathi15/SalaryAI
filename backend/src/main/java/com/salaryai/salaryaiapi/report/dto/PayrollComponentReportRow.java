package com.salaryai.salaryaiapi.report.dto;

/** Aggregated snapshot line; type is always EARNING or DEDUCTION. */
public record PayrollComponentReportRow(
        String type,
        String name,
        String amount,
        long count) {
}
