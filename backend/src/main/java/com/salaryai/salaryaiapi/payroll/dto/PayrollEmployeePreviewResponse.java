package com.salaryai.salaryaiapi.payroll.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record PayrollEmployeePreviewResponse(
        Long employeeId,
        String employeeCode,
        String employeeName,
        String status,
        String currency,
        BigDecimal basicSalary,
        int attendanceUnitsPerMonth,
        BigDecimal payableUnits,
        BigDecimal unpaidAbsenceUnits,
        BigDecimal totalEarnings,
        BigDecimal grossAmount,
        BigDecimal unpaidAbsenceDeduction,
        BigDecimal totalDeductions,
        BigDecimal netAmount,
        Map<String, Long> statusCounts,
        List<PayrollCalculationLineResponse> lines,
        List<String> warnings,
        List<String> errors) {
}
