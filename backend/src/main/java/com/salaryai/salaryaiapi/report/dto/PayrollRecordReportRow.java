package com.salaryai.salaryaiapi.report.dto;

/** Finalized payroll snapshot projection with money serialized as plain strings. */
public record PayrollRecordReportRow(
        String employeeCode,
        String employeeName,
        String status,
        String grossAmount,
        String totalDeductions,
        String netAmount,
        String currency,
        String payrollPeriodStatus) {
}
