package com.salaryai.salaryaiapi.report.dto;

/** Payroll period history projection; net total comes from finalized snapshots only. */
public record PayrollHistoryReportRow(
        int year,
        int month,
        String status,
        long employeeCount,
        String netTotal) {
}
