package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.payroll.exception.InvalidPayrollRequestException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** Bounded validation shared by payroll requests and calculations. */
public final class PayrollValidator {

    public static final int MIN_YEAR = 2000;
    public static final int MAX_YEAR = 2100;
    public static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
    public static final LocalDate MAX_DATE = LocalDate.of(2100, 12, 31);
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_EMPLOYEES_PER_PERIOD = 1000;

    private PayrollValidator() {
    }

    public static void yearMonth(int year, int month) {
        if (year < MIN_YEAR || year > MAX_YEAR || month < 1 || month > 12) {
            throw new InvalidPayrollRequestException("Invalid payroll year or month.");
        }
    }

    public static void page(int page, int size) {
        if (page < 0 || page > 1_000_000 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidPayrollRequestException("Invalid pagination parameters.");
        }
    }

    public static void boundedDate(LocalDate value, String field) {
        if (value == null) {
            throw new InvalidPayrollRequestException(field + " is required.");
        }
        if (value.isBefore(MIN_DATE) || value.isAfter(MAX_DATE)) {
            throw new InvalidPayrollRequestException(
                    field + " must be between " + MIN_DATE + " and " + MAX_DATE + ".");
        }
    }

    public static void optionalDate(LocalDate value, String field) {
        if (value != null) {
            boundedDate(value, field);
        }
    }

    public static void dateRange(LocalDate from, LocalDate to) {
        boundedDate(from, "Effective from");
        optionalDate(to, "Effective to");
        if (to != null && to.isBefore(from)) {
            throw new InvalidPayrollRequestException("Effective to must not be before effective from.");
        }
    }

    public static String currency(String value) {
        if (value == null || !value.trim().matches("^[A-Za-z]{3}$")) {
            throw new InvalidPayrollRequestException("Currency must be a three-letter code.");
        }
        return value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public static String componentName(String value) {
        if (value == null) {
            throw new InvalidPayrollRequestException("Component name is required.");
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty() || trimmed.length() > 100) {
            throw new InvalidPayrollRequestException(
                    "Component name must be between 1 and 100 characters.");
        }
        return trimmed;
    }

    public static BigDecimal amount(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw new InvalidPayrollRequestException(field + " must not be negative.");
        }
        if (value.scale() > 2) {
            throw new InvalidPayrollRequestException(field + " must have at most two decimal places.");
        }
        BigDecimal scaled = value.setScale(2, RoundingMode.UNNECESSARY);
        if (scaled.abs().compareTo(PayrollCalculator.MAX_DATABASE_MONEY) > 0) {
            throw new InvalidPayrollRequestException(field + " exceeds supported precision.");
        }
        return scaled;
    }

    public static int attendanceUnitsPerMonth(int value) {
        if (value < 1 || value > 31) {
            throw new InvalidPayrollRequestException(
                    "Attendance units per month must be between 1 and 31.");
        }
        return value;
    }
}
