package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record PayrollPeriodResponse(
        Long id,
        int year,
        int month,
        PayrollStatus status,
        int employeeCount,
        BigDecimal netTotal,
        Instant finalizedAt,
        String finalizedBy,
        Instant markedPaidAt,
        String markedPaidBy,
        long version) {

    public static PayrollPeriodResponse from(
            PayrollPeriod period, int employeeCount, BigDecimal netTotal) {

        return new PayrollPeriodResponse(
                period.getId(), period.getYear(), period.getMonth(), period.getStatus(),
                employeeCount, netTotal, period.getFinalizedAt(), period.getFinalizedBy(),
                period.getMarkedPaidAt(), period.getMarkedPaidBy(), period.getVersion());
    }
}
