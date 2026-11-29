package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.PaymentFrequency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SalaryConfigurationRequest(
        Long employeeId,
        String currency,
        PaymentFrequency paymentFrequency,
        BigDecimal basicSalary,
        Integer attendanceUnitsPerMonth,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        List<SalaryComponentRequest> components) {
}
