package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.AuditRecordResponse;
import com.salaryai.salaryaiapi.attendance.dto.DailyAttendanceResponse;
import com.salaryai.salaryaiapi.attendance.dto.MonthlySummaryResponse;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.attendance.dto.StatusCountResponse;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only attendance queries, always scoped to the authenticated organization. */
@Service
@Transactional(readOnly = true)
public class AttendanceQueryService {

    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final AttendanceAuditRecordRepository auditRecordRepository;
    private final EmployeeRepository employeeRepository;
    private final HolidayRepository holidayRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final AttendanceDomainSupport support;

    public AttendanceQueryService(
            DailyAttendanceRepository dailyAttendanceRepository,
            AttendanceAuditRecordRepository auditRecordRepository,
            EmployeeRepository employeeRepository,
            HolidayRepository holidayRepository,
            LeaveRequestRepository leaveRequestRepository,
            AttendanceDomainSupport support) {

        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.auditRecordRepository = auditRecordRepository;
        this.employeeRepository = employeeRepository;
        this.holidayRepository = holidayRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.support = support;
    }

    public PageResponse<DailyAttendanceResponse> listDaily(
            Long organizationId,
            Long employeeId,
            LocalDate fromDate,
            LocalDate toDate,
            AttendanceStatus status,
            int page,
            int size,
            String sortBy,
            String sortDirection) {

        AttendanceRequestValidator.page(page, size);
        AttendanceRequestValidator.dateRange(fromDate, toDate);
        Sort sort = Sort.by(
                AttendanceRequestValidator.direction(sortDirection),
                AttendanceRequestValidator.sortField(sortBy).property());
        PageRequest pageable = PageRequest.of(page, size, sort);

        Page<DailyAttendanceResponse> mapped = dailyAttendanceRepository
                .findByOrganizationIdWithFilters(
                        organizationId, employeeId, fromDate, toDate, status, pageable)
                .map(DailyAttendanceResponse::from);

        return toPage(mapped);
    }

    public DailyAttendanceResponse dailyDetail(Long organizationId, Long employeeId, LocalDate date) {
        if (date == null) {
            throw new com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException(
                    "Work date is required.");
        }
        return dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(organizationId, employeeId, date)
                .map(DailyAttendanceResponse::from)
                .orElseThrow(AttendanceNotFoundException::new);
    }

    public PageResponse<DailyAttendanceResponse> dailyOverview(
            Long organizationId, LocalDate date, int page, int size) {

        if (date == null) {
            throw new com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException(
                    "Work date is required.");
        }
        AttendanceRequestValidator.page(page, size);
        Page<DailyAttendanceResponse> mapped = dailyAttendanceRepository
                .findAllByOrganizationIdAndWorkDate(
                        organizationId, date, PageRequest.of(page, size))
                .map(DailyAttendanceResponse::from);
        return toPage(mapped);
    }

    public List<StatusCountResponse> statusCounts(Long organizationId, LocalDate date) {
        if (date == null) {
            throw new com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException(
                    "Work date is required.");
        }
        return dailyAttendanceRepository.countByStatus(organizationId, null, date, date)
                .stream()
                .map(row -> new StatusCountResponse(row.getStatus(), row.getTotal()))
                .toList();
    }

    public MonthlySummaryResponse monthlySummary(
            Long organizationId, Long employeeId, int year, int month) {

        AttendanceRequestValidator.yearMonth(year, month);
        YearMonth yearMonth = YearMonth.of(year, month);
        LocalDate from = yearMonth.atDay(1);
        LocalDate to = yearMonth.atEndOfMonth();

        List<DailyAttendanceRepository.StatusCount> rows =
                dailyAttendanceRepository.countByStatus(organizationId, employeeId, from, to);

        Map<AttendanceStatus, Long> counts = new EnumMap<>(AttendanceStatus.class);
        long total = 0;
        for (DailyAttendanceRepository.StatusCount row : rows) {
            counts.put(row.getStatus(), row.getTotal());
            total += row.getTotal();
        }
        if (employeeId != null) {
            long absent = deriveAbsentDays(organizationId, employeeId, from, to);
            if (absent > 0) {
                counts.put(AttendanceStatus.ABSENT, absent);
                total += absent;
            }
        }

        return new MonthlySummaryResponse(
                year,
                month,
                employeeId,
                total,
                counts,
                counts.getOrDefault(AttendanceStatus.PRESENT, 0L)
                        + counts.getOrDefault(AttendanceStatus.LATE, 0L)
                        + counts.getOrDefault(AttendanceStatus.HALF_DAY, 0L),
                counts.getOrDefault(AttendanceStatus.LATE, 0L),
                counts.getOrDefault(AttendanceStatus.INCOMPLETE, 0L));
    }

    /**
     * Derives absent working days from the same tenant-scoped rules used by the
     * punch pipeline. No synthetic daily rows are created, so history stays intact.
     */
    private long deriveAbsentDays(
            Long organizationId, Long employeeId, LocalDate from, LocalDate to) {

        var employee = employeeRepository.findByOrganizationIdAndId(organizationId, employeeId);
        if (employee.isEmpty()) {
            return 0;
        }
        LocalDate employmentStart = employee.get().getJoiningDate();
        LocalDate employmentEnd = employee.get().getDeactivatedAt() == null
                ? null : employee.get().getDeactivatedAt().toLocalDate();
        AttendanceSettings settings = support.requireSettings(organizationId);
        Set<LocalDate> recorded = new HashSet<>(dailyAttendanceRepository.findWorkDates(
                organizationId, employeeId, from, to));
        long absent = 0;
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            if (employmentStart != null && date.isBefore(employmentStart)) {
                continue;
            }
            if (employmentEnd != null && date.isAfter(employmentEnd)) {
                continue;
            }
            if (recorded.contains(date)) {
                continue;
            }
            var window = support.resolveWindow(organizationId, employeeId, date, settings);
            if (!window.workingDays().contains(date.getDayOfWeek())) {
                continue;
            }
            if (holidayRepository.findByOrganizationIdAndHolidayDate(organizationId, date).isPresent()) {
                continue;
            }
            if (leaveRequestRepository.countApprovedOnDate(
                    organizationId, employeeId, date) > 0) {
                continue;
            }
            absent++;
        }
        return absent;
    }

    public PageResponse<AuditRecordResponse> audit(
            Long organizationId,
            String entityType,
            Long entityId,
            Instant fromTime,
            Instant toTime,
            int page,
            int size) {

        AttendanceRequestValidator.page(page, size);
        if (fromTime != null && toTime != null && toTime.isBefore(fromTime)) {
            throw new com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException(
                    "End time must not be before start time.");
        }
        Page<AuditRecordResponse> mapped = auditRecordRepository
                .findByOrganizationIdWithFilters(
                        organizationId, entityType, entityId, fromTime, toTime,
                        PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt")))
                .map(AuditRecordResponse::from);
        return toPage(mapped);
    }

    private static <T> PageResponse<T> toPage(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast());
    }
}
