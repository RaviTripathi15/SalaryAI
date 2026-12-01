package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.AuditRecordResponse;
import com.salaryai.salaryaiapi.attendance.dto.DailyAttendanceResponse;
import com.salaryai.salaryaiapi.attendance.dto.MonthlySummaryResponse;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.attendance.dto.StatusCountResponse;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only attendance queries, always scoped to the authenticated organization. */
@Service
@Transactional(readOnly = true)
public class AttendanceQueryService {

    /** Matches the reporting range bound; derived absences are never unbounded. */
    private static final long MAX_DERIVATION_DAYS = 366;

    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final AttendanceAuditRecordRepository auditRecordRepository;
    private final EmployeeRepository employeeRepository;
    private final HolidayRepository holidayRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final EmployeeScheduleAssignmentRepository assignmentRepository;
    private final AttendanceDomainSupport support;

    public AttendanceQueryService(
            DailyAttendanceRepository dailyAttendanceRepository,
            AttendanceAuditRecordRepository auditRecordRepository,
            EmployeeRepository employeeRepository,
            HolidayRepository holidayRepository,
            LeaveRequestRepository leaveRequestRepository,
            EmployeeScheduleAssignmentRepository assignmentRepository,
            AttendanceDomainSupport support) {

        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.auditRecordRepository = auditRecordRepository;
        this.employeeRepository = employeeRepository;
        this.holidayRepository = holidayRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.assignmentRepository = assignmentRepository;
        this.support = support;
    }

    /**
     * An authoritative absence for a working day with no DailyAttendance row.
     * It is derived at read time and never persisted as a synthetic daily record.
     */
    public record DerivedAbsence(
            Long employeeId,
            LocalDate workDate,
            String employeeCode,
            String fullName) {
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
        AttendanceRequestValidator.boundedDate(date, "Work date");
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

        AttendanceRequestValidator.boundedDate(date, "Work date");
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
        AttendanceRequestValidator.boundedDate(date, "Work date");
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
        for (DailyAttendanceRepository.StatusCount row : rows) {
            counts.merge(row.getStatus(), row.getTotal(), Long::sum);
        }
        // One tenant-scoped derivation handles both a single employee and the
        // organization view, so an org-level month cannot silently undercount.
        for (DerivedAbsence absence : deriveAbsences(
                organizationId, employeeId == null ? null : List.of(employeeId), from, to)) {
            counts.merge(AttendanceStatus.ABSENT, 1L, Long::sum);
        }
        long total = counts.values().stream().mapToLong(Long::longValue).sum();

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

    /** Single-employee view over the same authoritative derivation used by reports. */
    public long deriveAbsentDays(
            Long organizationId, Long employeeId, LocalDate from, LocalDate to) {

        if (employeeId == null) {
            return 0L;
        }
        return deriveAbsences(organizationId, List.of(employeeId), from, to).size();
    }

    /**
     * Bulk, tenant-scoped absence derivation. Context lookups (employees, settings,
     * scheduled working days, holidays, approved leave and recorded dates) happen once
     * per window; no per-day or per-employee repository round trips are issued.
     * Employment dates, schedule working days, holidays, approved leave and corrections
     * (which mutate DailyAttendance rows in place) follow the punch pipeline rules.
     */
    public List<DerivedAbsence> deriveAbsences(
            Long organizationId, Collection<Long> employeeIds, LocalDate from, LocalDate to) {

        if (organizationId == null || from == null || to == null || to.isBefore(from)
                || ChronoUnit.DAYS.between(from, to) + 1 > MAX_DERIVATION_DAYS) {
            throw new InvalidAttendanceRequestException("Invalid date range.");
        }

        Set<Long> requested = employeeIds == null || employeeIds.isEmpty()
                ? null : new HashSet<>(employeeIds);
        List<Employee> employees = new ArrayList<>();
        for (Employee employee : employeeRepository.findAllByOrganizationId(organizationId)) {
            if (requested == null || requested.contains(employee.getId())) {
                employees.add(employee);
            }
        }
        if (employees.isEmpty()) {
            return List.of();
        }
        Set<Long> scopedIds = new HashSet<>();
        for (Employee employee : employees) {
            scopedIds.add(employee.getId());
        }
        List<Long> scopedIdList = new ArrayList<>(scopedIds);

        AttendanceSettings settings = support.requireSettings(organizationId);
        Set<DayOfWeek> defaultWorkingDays =
                support.parseWorkingDays(settings.getDefaultWorkingDays());

        Set<LocalDate> holidays = new HashSet<>();
        for (Holiday holiday : holidayRepository.findAllByOrganizationIdOrderByHolidayDateAsc(
                organizationId)) {
            LocalDate date = holiday.getHolidayDate();
            if (date != null && !date.isBefore(from) && !date.isAfter(to)) {
                holidays.add(date);
            }
        }

        Map<Long, Set<LocalDate>> recordedDates = new HashMap<>();
        for (DailyAttendance daily : dailyAttendanceRepository
                .findAllByOrganizationIdAndEmployeeIdInAndWorkDateBetween(
                        organizationId, scopedIdList, from, to)) {
            Long employeeId = daily.getEmployee() == null ? null : daily.getEmployee().getId();
            if (employeeId == null || !scopedIds.contains(employeeId)) {
                continue;
            }
            recordedDates.computeIfAbsent(employeeId, key -> new HashSet<>())
                    .add(daily.getWorkDate());
        }

        Map<Long, Set<LocalDate>> leaveDates = new HashMap<>();
        for (LeaveRequest leave : leaveRequestRepository.findApprovedInRange(
                organizationId, scopedIdList, LeaveStatus.APPROVED, from, to)) {
            Long employeeId = leave.getEmployee() == null ? null : leave.getEmployee().getId();
            if (employeeId == null || !scopedIds.contains(employeeId)) {
                continue;
            }
            LocalDate start = leave.getStartDate().isBefore(from) ? from : leave.getStartDate();
            LocalDate end = leave.getEndDate().isAfter(to) ? to : leave.getEndDate();
            Set<LocalDate> dates = leaveDates.computeIfAbsent(
                    employeeId, key -> new HashSet<>());
            for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
                dates.add(date);
            }
        }

        Map<Long, List<AssignmentWindow>> assignments = new HashMap<>();
        Map<String, Set<DayOfWeek>> workingDaysByPattern = new HashMap<>();
        for (EmployeeScheduleAssignment assignment
                : assignmentRepository.findAllByOrganizationIdOrderByEffectiveFromDesc(
                        organizationId)) {

            Long employeeId = assignment.getEmployee() == null
                    ? null : assignment.getEmployee().getId();
            AttendanceSchedule schedule = assignment.getSchedule();
            if (employeeId == null || !scopedIds.contains(employeeId) || schedule == null
                    || !schedule.isActive()
                    || assignment.getEffectiveFrom().isAfter(to)
                    || (assignment.getEffectiveTo() != null && assignment.getEffectiveTo().isBefore(from))
                    || schedule.getEffectiveFrom().isAfter(to)
                    || (schedule.getEffectiveTo() != null && schedule.getEffectiveTo().isBefore(from))) {
                continue;
            }
            Set<DayOfWeek> workingDays = workingDaysByPattern.computeIfAbsent(
                    schedule.getWorkingDays(), support::parseWorkingDays);
            assignments.computeIfAbsent(employeeId, key -> new ArrayList<>())
                    .add(new AssignmentWindow(
                            assignment.getEffectiveFrom(), assignment.getEffectiveTo(),
                            schedule.getEffectiveFrom(), schedule.getEffectiveTo(), workingDays));
        }
        for (List<AssignmentWindow> windows : assignments.values()) {
            windows.sort(Comparator.comparing(AssignmentWindow::effectiveFrom).reversed());
        }

        List<DerivedAbsence> derived = new ArrayList<>();
        for (Employee employee : employees) {
            Long employeeId = employee.getId();
            LocalDate employmentStart = employee.getJoiningDate();
            LocalDate employmentEnd = employee.getDeactivatedAt() == null
                    ? null : employee.getDeactivatedAt().toLocalDate();
            Set<LocalDate> recorded = recordedDates.getOrDefault(employeeId, Set.of());
            Set<LocalDate> onLeave = leaveDates.getOrDefault(employeeId, Set.of());
            List<AssignmentWindow> employeeAssignments =
                    assignments.getOrDefault(employeeId, List.of());
            String fullName = employee.getFirstName() + " " + employee.getLastName();

            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                if (employmentStart != null && date.isBefore(employmentStart)) {
                    continue;
                }
                if (employmentEnd != null && date.isAfter(employmentEnd)) {
                    continue;
                }
                if (recorded.contains(date) || holidays.contains(date) || onLeave.contains(date)) {
                    continue;
                }
                Set<DayOfWeek> workingDays = defaultWorkingDays;
                for (AssignmentWindow window : employeeAssignments) {
                    if (!date.isBefore(window.effectiveFrom())
                            && (window.effectiveTo() == null || !date.isAfter(window.effectiveTo()))
                            && !date.isBefore(window.scheduleEffectiveFrom())
                            && (window.scheduleEffectiveTo() == null
                                || !date.isAfter(window.scheduleEffectiveTo()))) {
                        workingDays = window.workingDays();
                        break;
                    }
                }
                if (!workingDays.contains(date.getDayOfWeek())) {
                    continue;
                }
                derived.add(new DerivedAbsence(
                        employeeId, date, employee.getEmployeeCode(), fullName));
            }
        }
        return derived;
    }

    /** Effective schedule window needed for working-day resolution only. */
    private record AssignmentWindow(
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            LocalDate scheduleEffectiveFrom,
            LocalDate scheduleEffectiveTo,
            Set<DayOfWeek> workingDays) {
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
        AttendanceRequestValidator.optionalInstant(fromTime, "Start time");
        AttendanceRequestValidator.optionalInstant(toTime, "End time");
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
