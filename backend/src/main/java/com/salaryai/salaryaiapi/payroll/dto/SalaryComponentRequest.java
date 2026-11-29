package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.SalaryComponentType;

import java.math.BigDecimal;

public record SalaryComponentRequest(
        SalaryComponentType type,
        String name,
        BigDecimal amount) {
}
