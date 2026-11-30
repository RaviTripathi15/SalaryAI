package com.salaryai.salaryaiapi.report.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Attendance status keys are top-level and match {@code AttendanceStatus} names.
 *
 * <p>{@code totalRecords} and the status counts are the displayed distribution:
 * they honour the optional {@code statusFilter}, and derived (unrecorded) absences
 * are included just like persisted rows. The percentage is deliberately computed
 * from the full, unfiltered distribution so that filtering cannot turn it into
 * 100% or 0%. Its basis is {@code chargeableDays}: every counted day except
 * HOLIDAY and WEEK_OFF, including derived ABSENT days.
 * {@code presentEquivalentDays} counts PRESENT, LATE and HALF_DAY as one day each,
 * matching the authoritative monthly summary.</p>
 */
public record AttendanceSummaryResponse(
        LocalDate fromDate,
        LocalDate toDate,
        long totalRecords,
        long PRESENT,
        long ABSENT,
        long LATE,
        long HALF_DAY,
        long INCOMPLETE,
        long ON_LEAVE,
        long HOLIDAY,
        long WEEK_OFF,
        BigDecimal attendancePercentage,
        String statusFilter,
        long unfilteredTotalRecords,
        long chargeableDays,
        long presentEquivalentDays,
        long derivedAbsentDays) {
}
