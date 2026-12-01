package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.AttendanceSortField;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import org.springframework.data.domain.Sort;

import java.time.Instant;
import java.time.LocalDate;

/** Shared request-bound validation. All values are bounded and allowlisted. */
public final class AttendanceRequestValidator {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_PAGE_NUMBER = 1_000_000;
    public static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
    public static final LocalDate MAX_DATE = LocalDate.of(2100, 12, 31);

    private AttendanceRequestValidator() {
    }

    public static void page(int page, int size) {
        if (page < 0 || page > MAX_PAGE_NUMBER) {
            throw new InvalidAttendanceRequestException("Invalid page index.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAttendanceRequestException(
                    "Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }
    }

    public static Sort.Direction direction(String direction) {
        if (direction == null || direction.isBlank()) {
            return Sort.Direction.ASC;
        }
        String normalized = direction.strip().toUpperCase(java.util.Locale.ROOT);
        if ("ASC".equals(normalized)) {
            return Sort.Direction.ASC;
        }
        if ("DESC".equals(normalized)) {
            return Sort.Direction.DESC;
        }
        throw new InvalidAttendanceRequestException("Invalid sort direction.");
    }

    public static AttendanceSortField sortField(String sortBy) {
        AttendanceSortField field = AttendanceSortField.from(sortBy);
        if (field == null) {
            throw new InvalidAttendanceRequestException("Invalid sort field.");
        }
        return field;
    }

    public static void dateRange(LocalDate fromDate, LocalDate toDate) {
        boundedDate(fromDate, "Start date");
        boundedDate(toDate, "End date");
        if (fromDate != null && toDate != null && toDate.isBefore(fromDate)) {
            throw new InvalidAttendanceRequestException(
                    "End date must not be before start date.");
        }
    }

    public static void boundedDate(LocalDate value, String field) {
        if (value == null) {
            return;
        }
        if (value.isBefore(MIN_DATE) || value.isAfter(MAX_DATE)) {
            throw new InvalidAttendanceRequestException(
                    field + " must be between " + MIN_DATE + " and " + MAX_DATE + ".");
        }
    }

    /** Explicit name for optional bounded dates such as a payroll lock-through date. */
    public static void optionalDate(LocalDate value, String field) {
        boundedDate(value, field);
    }

    public static void instant(Instant value, String field) {
        if (value == null) {
            throw new InvalidAttendanceRequestException(field + " is required.");
        }
        optionalInstant(value, field);
    }

    public static void optionalInstant(Instant value, String field) {
        if (value == null) {
            return;
        }
        if (value.isBefore(MIN_DATE.atStartOfDay(java.time.ZoneOffset.UTC).toInstant())
                || value.isAfter(MAX_DATE.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant())) {
            throw new InvalidAttendanceRequestException(
                    field + " must be between " + MIN_DATE + " and " + MAX_DATE + ".");
        }
    }

    public static int boundedMinutes(long minutes, String field) {
        if (minutes < 0 || minutes > Integer.MAX_VALUE) {
            throw new InvalidAttendanceRequestException(field + " is outside the supported range.");
        }
        return (int) minutes;
    }

    public static void yearMonth(int year, int month) {
        if (year < 2000 || year > 2100 || month < 1 || month > 12) {
            throw new InvalidAttendanceRequestException("Invalid year or month.");
        }
    }
}
