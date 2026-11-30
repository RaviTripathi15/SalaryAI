package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollRecordSegment;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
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
        BigDecimal paidLeaveUnits,
        BigDecimal unpaidLeaveUnits,
        BigDecimal totalEarnings,
        BigDecimal grossAmount,
        BigDecimal unpaidAbsenceDeduction,
        BigDecimal totalDeductions,
        BigDecimal netAmount,
        List<PayrollCalculationLineResponse> lines,
        List<PayrollSegmentResponse> segments,
        List<String> warnings) {

    public static PayrollRecordResponse from(PayrollRecord record) {
        List<String> warnings = split(record.getWarnings());

        return new PayrollRecordResponse(
                record.getId(),
                record.getPeriod().getId(),
                record.getPeriod().getYear(),
                record.getPeriod().getMonth(),
                record.getEmployee().getId(),
                record.getEmployeeCode(),
                record.getEmployeeName(),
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
                record.getPaidLeaveUnits(),
                record.getUnpaidLeaveUnits(),
                record.getTotalEarnings(),
                record.getGrossAmount(),
                record.getUnpaidAbsenceDeduction(),
                record.getTotalDeductions(),
                record.getNetAmount(),
                record.getSnapshotLines().stream()
                        .map(line -> new PayrollCalculationLineResponse(
                                line.getType().name(), line.getName(), line.getAmount()))
                        .toList(),
                record.getSegments().stream().map(PayrollRecordResponse::fromSegment).toList(),
                warnings);
    }

    private static PayrollSegmentResponse fromSegment(PayrollRecordSegment segment) {
        return new PayrollSegmentResponse(
                segment.getSequence(),
                segment.getFrom(),
                segment.getTo(),
                segment.getSalaryConfigurationId(),
                segment.getSalaryConfigurationVersion(),
                segment.getSalaryEffectiveFrom(),
                segment.getSalaryEffectiveTo(),
                segment.getCurrency(),
                segment.getAttendanceUnitsPerMonth(),
                segment.getMonthlyBasicSalary(),
                segment.getChargeableUnits(),
                segment.getPayableUnits(),
                segment.getUnpaidAbsenceUnits(),
                segment.getPaidLeaveUnits(),
                segment.getUnpaidLeaveUnits(),
                segment.getBasicSalary(),
                segment.getTotalEarnings(),
                segment.getGrossAmount(),
                segment.getUnpaidAbsenceDeduction(),
                segment.getTotalDeductions(),
                segment.getNetAmount(),
                split(segment.getWarnings()),
                split(segment.getErrors()));
    }

    private static List<String> split(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String token : Arrays.stream(value.split(",")).map(String::strip).toList()) {
            if (!token.isEmpty()) {
                result.add(token);
            }
        }
        return List.copyOf(result);
    }
}
