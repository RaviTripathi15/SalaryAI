package com.salaryai.salaryaiapi.payroll.dto;

import java.time.LocalDate;
import java.util.List;

public record PayrollPreviewResponse(
        int year,
        int month,
        String formulaVersion,
        String formulaDescription,
        LocalDate attendancePayrollLockThrough,
        int employeeCount,
        List<PayrollEmployeePreviewResponse> employees,
        List<String> periodWarnings) {
}
