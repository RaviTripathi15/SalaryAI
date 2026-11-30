package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.report.exception.InvalidReportRequestException;
import com.salaryai.salaryaiapi.report.exception.ReportExportTooLargeException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** All report parameters are bounded before they reach persistence or export code. */
public final class ReportValidator {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_NUMBER = 10_000;
    public static final int MAX_LIST_SIZE = 100;
    public static final int MAX_SEARCH_LENGTH = 100;
    public static final int MAX_DEPARTMENT_LENGTH = 100;
    public static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
    public static final LocalDate MAX_DATE = LocalDate.of(2100, 12, 31);
    public static final long MAX_RANGE_DAYS = 366;
    public static final String UNKNOWN_DEPARTMENT = "(unknown)";

    private ReportValidator() {
    }

    public static void page(int page, int size) {
        if (page < 0 || page > MAX_PAGE_NUMBER) {
            throw new InvalidReportRequestException("Invalid page index.");
        }
        if (size < 1 || size > MAX_LIST_SIZE) {
            throw new InvalidReportRequestException("Page size must be between 1 and 100.");
        }
    }

    public static void exportRows(long rows) {
        if (rows > ReportExportTooLargeException.MAX_EXPORT_ROWS) {
            throw new ReportExportTooLargeException();
        }
    }

    public static void yearMonth(int year, int month) {
        if (year < 2000 || year > 2100 || month < 1 || month > 12) {
            throw new InvalidReportRequestException("Invalid year or month.");
        }
    }

    public static void yearMonthRange(
            int fromYear, int fromMonth, int toYear, int toMonth) {

        yearMonth(fromYear, fromMonth);
        yearMonth(toYear, toMonth);
        if (toYear < fromYear || (toYear == fromYear && toMonth < fromMonth)) {
            throw new InvalidReportRequestException(
                    "From year/month must not be after to year/month.");
        }
    }

    /** Required ranges are used by attendance reports; optional ranges filter joining dates. */
    public static void dateRange(LocalDate fromDate, LocalDate toDate, boolean required) {
        if (required && (fromDate == null || toDate == null)) {
            throw new InvalidReportRequestException("Invalid date range.");
        }
        boundedDate(fromDate, "fromDate");
        boundedDate(toDate, "toDate");
        if (fromDate == null || toDate == null) {
            return;
        }
        if (toDate.isBefore(fromDate)) {
            throw new InvalidReportRequestException(
                    "From date must not be after to date.");
        }
        if (ChronoUnit.DAYS.between(fromDate, toDate) + 1 > MAX_RANGE_DAYS) {
            throw new InvalidReportRequestException("Invalid date range.");
        }
    }

    public static void boundedDate(LocalDate value, String field) {
        if (value == null) {
            return;
        }
        if (value.isBefore(MIN_DATE) || value.isAfter(MAX_DATE)) {
            throw new InvalidReportRequestException("Invalid date range.");
        }
    }

    public static String searchPattern(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        String trimmed = search.strip();
        validateMaxLength(trimmed, MAX_SEARCH_LENGTH);
        String escaped = trimmed.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    public static String departmentFilter(String department) {
        if (department == null || department.isBlank()) {
            return null;
        }
        String trimmed = department.strip();
        validateMaxLength(trimmed, MAX_DEPARTMENT_LENGTH);
        return trimmed;
    }

    private static void validateMaxLength(String value, int maxLength) {
        if (value.length() > maxLength) {
            throw new InvalidReportRequestException("Invalid request.");
        }
    }

    public static boolean unknownDepartment(String department) {
        return UNKNOWN_DEPARTMENT.equalsIgnoreCase(departmentFilter(department));
    }

    /** Maps internal null/blank departments to the stable public sentinel. */
    public static String displayDepartment(String department) {
        return department == null || department.isBlank()
                ? UNKNOWN_DEPARTMENT : department;
    }
}
