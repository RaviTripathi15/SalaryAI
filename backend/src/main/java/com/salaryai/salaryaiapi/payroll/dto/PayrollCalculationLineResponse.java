package com.salaryai.salaryaiapi.payroll.dto;

import java.math.BigDecimal;

public record PayrollCalculationLineResponse(
        String type,
        String name,
        BigDecimal amount) {
}
