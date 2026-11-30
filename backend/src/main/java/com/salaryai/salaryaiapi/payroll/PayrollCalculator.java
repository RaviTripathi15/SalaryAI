package com.salaryai.salaryaiapi.payroll;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Transparent, deterministic payroll arithmetic. No country-specific tax or
 * statutory rule is applied. Money is BigDecimal with HALF_UP rounding at two
 * decimal places at every line and total.
 *
 * <p>Formula version 1.0 priced a whole calendar month. Version 2.0 keeps that
 * result for a full month and adds employment-window and salary-segment
 * proration:</p>
 * <pre>
 * chargeable units = payable units + unpaid absence units
 * prorated amount  = monthly amount x chargeable units / attendance units per month
 * gross earnings   = prorated basic salary + prorated configured earnings
 * absence deduct   = monthly basic salary x unpaid absence units / divisor
 * total deductions = prorated configured deductions + absence deduct
 * net payable      = gross earnings - total deductions
 * </pre>
 *
 * <p>Attendance units and unpaid absence units come from the authoritative
 * Attendance module. Approved paid leave is chargeable and payable; approved
 * unpaid leave is chargeable but not payable. Holidays and non-working days are
 * not charged unless an authoritative daily record says otherwise.</p>
 */
public final class PayrollCalculator {

    public static final String FORMULA_VERSION = "2.0";
    public static final BigDecimal MAX_DATABASE_MONEY = new BigDecimal("99999999999999999.99");
    public static final BigDecimal MAX_DATABASE_UNITS = new BigDecimal("99999.99");
    private static final int MONEY_SCALE = 2;
    private static final int UNIT_SCALE = 2;

    private PayrollCalculator() {
    }

    public record Component(String name, BigDecimal amount) {
    }

    /** Whole-month input retained for direct formula tests and compatibility. */
    public record Input(
            BigDecimal basicSalary,
            int attendanceUnitsPerMonth,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            List<Component> earnings,
            List<Component> deductions) {
    }

    /**
     * One effective-dated salary slice. All values are monthly amounts and the
     * chargeable units for the slice; proration happens internally.
     */
    public record SegmentInput(
            BigDecimal monthlyBasic,
            int attendanceUnitsPerMonth,
            BigDecimal chargeableUnits,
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
        requireDivisor(divisor);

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

    /**
     * Prices one salary segment without clamping invalid input. Invalid unit
     * invariants are rejected so callers can surface a blocking validation error
     * instead of silently changing the amount paid.
     */
    public static Result calculateProrated(SegmentInput input) {
        int divisor = input.attendanceUnitsPerMonth();
        requireDivisor(divisor);

        BigDecimal monthlyBasic = money(input.monthlyBasic());
        BigDecimal chargeable = requireUnits(input.chargeableUnits(), "Chargeable units");
        BigDecimal payable = requireUnits(input.payableUnits(), "Payable units");
        BigDecimal absence = requireUnits(input.unpaidAbsenceUnits(), "Unpaid absence units");

        if (absence.compareTo(chargeable) > 0) {
            throw new IllegalArgumentException("Unpaid absence units exceed chargeable units.");
        }
        if (payable.add(absence).compareTo(chargeable) != 0) {
            throw new IllegalArgumentException(
                    "Payable units plus unpaid absence units must equal chargeable units.");
        }

        BigDecimal proratedBasic = prorate(monthlyBasic, chargeable, divisor);
        BigDecimal totalEarnings = proratedSum(input.earnings(), chargeable, divisor);
        BigDecimal gross = money(proratedBasic.add(totalEarnings));
        BigDecimal absenceDeduction = monthlyBasic
                .multiply(absence)
                .divide(BigDecimal.valueOf(divisor), MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal configuredDeductions = proratedSum(input.deductions(), chargeable, divisor);
        BigDecimal totalDeductions = money(configuredDeductions.add(absenceDeduction));
        BigDecimal net = money(gross.subtract(totalDeductions));

        List<String> warnings = new ArrayList<>();
        if (monthlyBasic.signum() <= 0) {
            warnings.add("NON_POSITIVE_BASIC_SALARY");
        }
        if (payable.compareTo(BigDecimal.valueOf(divisor)) > 0) {
            warnings.add("PAYABLE_UNITS_EXCEED_DIVISOR");
        }
        if (chargeable.compareTo(BigDecimal.valueOf(divisor)) > 0) {
            warnings.add("CHARGEABLE_UNITS_EXCEED_DIVISOR");
        }
        if (net.signum() < 0) {
            warnings.add("NEGATIVE_NET_PAYABLE");
        }

        return new Result(
                proratedBasic, totalEarnings, gross, absenceDeduction, totalDeductions, net,
                List.copyOf(warnings));
    }

    /** Sums segment results in deterministic sequence with de-duplicated warnings. */
    public static Result sum(List<Result> results, List<String> extraWarnings) {
        BigDecimal basic = BigDecimal.ZERO;
        BigDecimal earnings = BigDecimal.ZERO;
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal absence = BigDecimal.ZERO;
        BigDecimal deductions = BigDecimal.ZERO;
        BigDecimal net = BigDecimal.ZERO;
        Set<String> warnings = new LinkedHashSet<>();

        for (Result result : results) {
            basic = basic.add(money(result.basicSalary()));
            earnings = earnings.add(money(result.totalEarnings()));
            gross = gross.add(money(result.grossEarnings()));
            absence = absence.add(money(result.unpaidAbsenceDeduction()));
            deductions = deductions.add(money(result.totalDeductions()));
            net = net.add(money(result.netPayable()));
            warnings.addAll(result.warnings());
        }
        warnings.addAll(extraWarnings);

        return new Result(
                money(basic), money(earnings), money(gross), money(absence), money(deductions),
                money(net), List.copyOf(warnings));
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

    private static BigDecimal requireUnits(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(field + " must not be negative.");
        }
        return value.setScale(UNIT_SCALE, RoundingMode.UNNECESSARY);
    }

    private static void requireDivisor(int divisor) {
        if (divisor < 1 || divisor > 31) {
            throw new IllegalArgumentException("Attendance units per month must be between 1 and 31.");
        }
    }

    private static BigDecimal prorate(BigDecimal monthlyAmount, BigDecimal units, int divisor) {
        return money(monthlyAmount
                .multiply(units)
                .divide(BigDecimal.valueOf(divisor), MONEY_SCALE, RoundingMode.HALF_UP));
    }

    private static BigDecimal proratedSum(List<Component> components, BigDecimal units, int divisor) {
        BigDecimal total = BigDecimal.ZERO;
        if (components == null) {
            return money(total);
        }
        for (Component component : components) {
            total = total.add(prorate(money(component.amount()), units, divisor));
        }
        return money(total);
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
