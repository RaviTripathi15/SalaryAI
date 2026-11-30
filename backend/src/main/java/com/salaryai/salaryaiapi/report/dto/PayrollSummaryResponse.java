package com.salaryai.salaryaiapi.report.dto;

import java.util.Map;

/**
 * Payroll totals are taken only from FINALIZED/PAID record snapshots.
 *
 * <p>{@code periodStatus} and {@code draftPeriod} describe the payroll period
 * itself. {@code statusCounts} contains record counts only and deliberately has
 * no DRAFT key: a draft period is a period state, not a number of records.
 * PAID is an organization-side marker, never a bank transfer assertion.</p>
 */
public record PayrollSummaryResponse(
        int year,
        int month,
        String periodStatus,
        boolean draftPeriod,
        long employeeCount,
        String grossTotal,
        String deductionsTotal,
        String netTotal,
        Map<String, Long> statusCounts) {
}
