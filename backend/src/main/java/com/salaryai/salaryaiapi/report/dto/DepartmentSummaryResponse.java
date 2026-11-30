package com.salaryai.salaryaiapi.report.dto;

/** Null and blank departments are reported under the literal "(unknown)" bucket. */
public record DepartmentSummaryResponse(
        String department,
        long total,
        long active,
        long inactive) {
}
