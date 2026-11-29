package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

public record PayrollRecordResponse(
        Long id,
        Long periodId,
        int year,
        int month,
        Long employeeId,
        String employeeCode,
        String employeeName,
        PayrollStatus status,
        String currency,
        String formulaVersion,
        LocalDate salaryEffectiveFrom,
        LocalDate salaryEffectiveTo,
        LocalDate attendancePayrollLockThrough,
        BigDecimal basicSalary,
        int attendanceUnitsPerMonth,
        BigDecimal payableUnits,
        BigDecimal unpaidAbsenceUnits,
        BigDecimal totalEarnings,
        BigDecimal grossAmount,
        BigDecimal unpaidAbsenceDeduction,
        BigDecimal totalDeductions,
        BigDecimal netAmount,
        List<PayrollCalculationLineResponse> lines,
        List<String> warnings) {

    public static PayrollRecordResponse from(PayrollRecord record) {
        List<String> warnings = record.getWarnings() == null || record.getWarnings().isBlank()
                ? List.of()
                : Arrays.stream(record.getWarnings().split(","))
                        .map(String::strip)
                        .filter(value -> !value.isEmpty())
                        .toList();

        return new PayrollRecordResponse(
                record.getId(),
                record.getPeriod().getId(),
                record.getPeriod().getYear(),
                record.getPeriod().getMonth(),
                record.getEmployee().getId(),
                record.getEmployee().getEmployeeCode(),
                record.getEmployee().getFirstName() + " " + record.getEmployee().getLastName(),
                record.getStatus(),
                record.getCurrency(),
                record.getFormulaVersion(),
                record.getSalaryEffectiveFrom(),
                record.getSalaryEffectiveTo(),
                record.getAttendancePayrollLockThrough(),
                record.getBasicSalary(),
                record.getAttendanceUnitsPerMonth(),
                record.getPayableUnits(),
                record.getUnpaidAbsenceUnits(),
                record.getTotalEarnings(),
                record.getGrossAmount(),
                record.getUnpaidAbsenceDeduction(),
                record.getTotalDeductions(),
                record.getNetAmount(),
                record.getSnapshotLines().stream()
                        .map(line -> new PayrollCalculationLineResponse(
                                line.getType().name(), line.getName(), line.getAmount()))
                        .toList(),
                warnings);
    }
}
