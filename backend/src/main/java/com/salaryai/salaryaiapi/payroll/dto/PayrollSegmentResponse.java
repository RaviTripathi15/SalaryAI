package com.salaryai.salaryaiapi.payroll.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** One effective-dated salary slice used by a finalized payroll calculation. */
public record PayrollSegmentResponse(
        int sequence,
        LocalDate from,
        LocalDate to,
        Long salaryConfigurationId,
        long salaryConfigurationVersion,
        LocalDate salaryEffectiveFrom,
        LocalDate salaryEffectiveTo,
        String currency,
        int attendanceUnitsPerMonth,
        BigDecimal monthlyBasicSalary,
        BigDecimal chargeableUnits,
        BigDecimal payableUnits,
        BigDecimal unpaidAbsenceUnits,
        BigDecimal paidLeaveUnits,
        BigDecimal unpaidLeaveUnits,
        BigDecimal basicSalary,
        BigDecimal totalEarnings,
        BigDecimal grossAmount,
        BigDecimal unpaidAbsenceDeduction,
        BigDecimal totalDeductions,
        BigDecimal netAmount,
        List<String> warnings,
        List<String> errors) {
}
