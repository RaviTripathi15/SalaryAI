package com.salaryai.salaryaiapi.payroll;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Transparent, deterministic payroll arithmetic. No country-specific tax or
 * statutory rule is applied. Money is BigDecimal with HALF_UP rounding at two
 * decimal places at every line and total.
 *
 * <p>Formula version 1.0:</p>
 * <pre>
 * gross earnings        = basic salary + sum(configured earnings)
 * unpaid absence deduct = basic salary * unpaid absence units / attendance units per month
 * total deductions      = sum(configured deductions) + unpaid absence deduct
 * net payable           = gross earnings - total deductions
 * </pre>
 *
 * <p>Attendance units and unpaid absence units come from the authoritative
 * Attendance module. Approved leave, holidays and weekends are not treated as
 * unpaid by this engine; the Attendance module only reports unpaid absences for
 * working days without leave or holiday.</p>
 */
public final class PayrollCalculator {

    public static final String FORMULA_VERSION = "1.0";
    private static final int MONEY_SCALE = 2;
    private static final int UNIT_SCALE = 2;

    private PayrollCalculator() {
    }

    public record Component(String name, BigDecimal amount) {
    }

    public record Input(
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            List<Component> earnings,
            List<Component> deductions) {
    }

    public record Result(
            BigDecimal basicSalary,
            BigDecimal totalEarnings,
            BigDecimal grossEarnings,
            BigDecimal unpaidAbsenceDeduction,
            BigDecimal totalDeductions,
            BigDecimal netPayable,
            List<String> warnings) {
    }

    public static Result calculate(Input input) {
        BigDecimal basic = money(input.basicSalary());
        int divisor = input.attendanceUnitsPerMonth();
        if (divisor < 1 || divisor > 31) {
            throw new IllegalArgumentException("Attendance units per month must be between 1 and 31.");
        }

        BigDecimal totalEarnings = sum(input.earnings());
        BigDecimal gross = money(basic.add(totalEarnings));

        BigDecimal absenceUnits = units(input.unpaidAbsenceUnits());
        BigDecimal absenceDeduction = basic
                .multiply(absenceUnits)
                .divide(BigDecimal.valueOf(divisor), MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal configuredDeductions = sum(input.deductions());
        BigDecimal totalDeductions = money(configuredDeductions.add(absenceDeduction));
        BigDecimal net = money(gross.subtract(totalDeductions));

        List<String> warnings = new ArrayList<>();
        if (basic.signum() <= 0) {
            warnings.add("NON_POSITIVE_BASIC_SALARY");
        }
        BigDecimal payable = units(input.payableUnits());
        if (payable.compareTo(BigDecimal.valueOf(divisor)) > 0) {
            warnings.add("PAYABLE_UNITS_EXCEED_DIVISOR");
        }
        if (net.signum() < 0) {
            warnings.add("NEGATIVE_NET_PAYABLE");
        }

        return new Result(
                basic, totalEarnings, gross, absenceDeduction, totalDeductions, net,
                List.copyOf(warnings));
    }

    public static BigDecimal money(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        }
        return value.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal units(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            return BigDecimal.ZERO.setScale(UNIT_SCALE, RoundingMode.UNNECESSARY);
        }
        return value.setScale(UNIT_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<Component> components) {
        BigDecimal total = BigDecimal.ZERO;
        if (components == null) {
            return money(total);
        }
        for (Component component : components) {
            total = total.add(money(component.amount()));
        }
        return money(total);
    }
}
