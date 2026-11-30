package com.salaryai.salaryaiapi.report.dto;

/** Organization-scoped employee counts. */
public record EmployeeSummaryResponse(
        long totalEmployees,
        long activeEmployees,
        long inactiveEmployees) {
}
