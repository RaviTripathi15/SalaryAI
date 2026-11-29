package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.PaymentFrequency;
import com.salaryai.salaryaiapi.payroll.SalaryConfiguration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SalaryConfigurationResponse(
        Long id,
        Long employeeId,
        String employeeCode,
        String employeeName,
        String currency,
        PaymentFrequency paymentFrequency,
        BigDecimal basicSalary,
        int attendanceUnitsPerMonth,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        boolean active,
        long version,
        List<SalaryComponentResponse> components) {

    public static SalaryConfigurationResponse from(SalaryConfiguration configuration) {
        return new SalaryConfigurationResponse(
                configuration.getId(),
                configuration.getEmployee().getId(),
                configuration.getEmployee().getEmployeeCode(),
                configuration.getEmployee().getFirstName() + " "
                        + configuration.getEmployee().getLastName(),
                configuration.getCurrency(),
                configuration.getPaymentFrequency(),
                configuration.getBasicSalary(),
                configuration.getAttendanceUnitsPerMonth(),
                configuration.getEffectiveFrom(),
                configuration.getEffectiveTo(),
                configuration.isActive(),
                configuration.getVersion(),
                configuration.getComponents().stream()
                        .map(SalaryComponentResponse::from)
                        .toList());
    }
}
