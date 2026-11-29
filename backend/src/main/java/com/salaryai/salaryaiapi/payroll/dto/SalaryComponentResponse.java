package com.salaryai.salaryaiapi.payroll.dto;

import com.salaryai.salaryaiapi.payroll.SalaryComponent;
import com.salaryai.salaryaiapi.payroll.SalaryComponentType;

import java.math.BigDecimal;

public record SalaryComponentResponse(
        Long id,
        SalaryComponentType type,
        String name,
        BigDecimal amount) {

    public static SalaryComponentResponse from(SalaryComponent component) {
        return new SalaryComponentResponse(
                component.getId(), component.getType(), component.getName(), component.getAmount());
    }
}
