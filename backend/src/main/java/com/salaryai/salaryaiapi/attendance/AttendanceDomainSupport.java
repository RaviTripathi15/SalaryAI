package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.attendance.exception.StaleAttendanceVersionException;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.lock.BusinessLockService;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Shared tenant lookups, timezone handling and attendance arithmetic. */
@Service
@Transactional
public class AttendanceDomainSupport {

    private static final Set<String> DAY_CODES = Set.of(
            "MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private final BusinessLockService locks;
    private final EmployeeRepository employeeRepository;
    private final OrganizationRepository organizationRepository;
    private final AttendanceSettingsRepository settingsRepository;
    private final AttendanceScheduleRepository scheduleRepository;
    private final EmployeeScheduleAssignmentRepository assignmentRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final AttendanceAuditRecordRepository auditRecordRepository;
    private final AttendanceEventRepository eventRepository;

    public AttendanceDomainSupport(
            BusinessLockService locks,
            EmployeeRepository employeeRepository,
            OrganizationRepository organizationRepository,
            AttendanceSettingsRepository settingsRepository,
            AttendanceScheduleRepository scheduleRepository,
            EmployeeScheduleAssignmentRepository assignmentRepository,
            LeaveTypeRepository leaveTypeRepository,
            AttendanceAuditRecordRepository auditRecordRepository,
            AttendanceEventRepository eventRepository) {

        this.locks = locks;
        this.employeeRepository = employeeRepository;
        this.organizationRepository = organizationRepository;
        this.settingsRepository = settingsRepository;
        this.scheduleRepository = scheduleRepository;
        this.assignmentRepository = assignmentRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.auditRecordRepository = auditRecordRepository;
        this.eventRepository = eventRepository;
    }

    /** Effective schedule for the employee on a work date. Never falls back across tenants. */
    public record ScheduleWindow(
            String name,
            LocalTime startTime,
            LocalTime endTime,
            int breakMinutes,
            Set<DayOfWeek> workingDays,
            boolean overnight,
            boolean assigned) {
    }

    /** Result of pairing immutable events for one work date. */
    public record CalculationResult(
            boolean hasEvents,
            AttendanceStatus status,
            Instant firstCheckIn,
            Instant lastCheckOut,
            long workedMinutes,
            long lateMinutes,
            int breakMinutes) {
    }

    /** One coherent set of inputs used to calculate or recalculate a work date. */
    public record CalculationContext(
            ZoneId zone,
            ScheduleWindow window,
            int gracePeriodMinutes,
            CalculationPolicy policy) {
    }

    public Organization organizationRef(Long organizationId) {
        return organizationRepository.getReferenceById(organizationId);
    }

    public Employee requireEmployee(Long organizationId, Long employeeId) {
        if (employeeId == null || employeeId <= 0) {
            throw new InvalidAttendanceRequestException("Employee is required.");
        }
        return employeeRepository.findByOrganizationIdAndId(organizationId, employeeId)
                .orElseThrow(AttendanceNotFoundException::new);
    }

    public Employee requireActiveEmployee(Long organizationId, Long employeeId) {
        Employee employee = requireEmployee(organizationId, employeeId);
        if (employee.getEmploymentStatus() != EmploymentStatus.ACTIVE) {
            throw new com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException(
                    "Attendance activity is not allowed for an inactive employee.");
        }
        return employee;
    }

    public AttendanceSettings requireSettings(Long organizationId) {
        return settingsRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new InvalidAttendanceRequestException(
                        "Attendance settings are not configured for this organization."));
    }

    /**
     * Acquires an attendance fact lock. Callers must first hold the shared
     * organization freeze so that every payroll finalization is mutually
     * consistent with attendance mutation.
     */
    public void acquireLock(Long organizationId, String subject, long subjectId) {
        locks.acquireAttendanceSubject(organizationId, subject, subjectId);
    }

    /** Acquires a configuration lock. Callers must already hold the organization lock. */
    public void acquireConfigurationLock(Long organizationId, String subject, long subjectId) {
        locks.acquireConfiguration(organizationId, subject, subjectId);
    }

    /** Acquires the organization-wide freeze in shared or exclusive mode. */
    public void acquireOrganizationFreeze(Long organizationId, boolean exclusive) {
        locks.acquireOrganizationGovernance(organizationId, exclusive);
    }

    public boolean isPayrollLocked(AttendanceSettings settings, LocalDate workDate) {
        return settings.getPayrollLockThrough() != null
                && workDate != null
                && !workDate.isAfter(settings.getPayrollLockThrough());
    }

    public void requirePayrollUnlocked(AttendanceSettings settings, LocalDate workDate) {
        if (isPayrollLocked(settings, workDate)) {
            throw new AttendanceConflictException(
                    "Attendance for this work date is payroll locked.");
        }
    }

    /**
     * Rejects a date range that touches any payroll-locked day. The lock is
     * cumulative: the lock-through date and every earlier date are locked. For
     * a valid, ordered range, that means it is unlocked exactly when its start
     * date is strictly after the lock-through date. Null or inverted ranges are
     * invalid requests; a locked range is a conflict.
     */
    public void requirePayrollUnlockedRange(
            AttendanceSettings settings, LocalDate from, LocalDate to) {

        if (settings == null) {
            throw new InvalidAttendanceRequestException("Attendance settings are required.");
        }
        AttendanceRequestValidator.dateRange(from, to);
        if (from == null || to == null) {
            throw new InvalidAttendanceRequestException("Start date and end date are required.");
        }

        LocalDate lockThrough = settings.getPayrollLockThrough();
        if (lockThrough != null && !from.isAfter(lockThrough)) {
            throw new AttendanceConflictException(
                    "Attendance for this work date is payroll locked.");
        }
    }

    public AttendanceSchedule requireSchedule(Long organizationId, Long scheduleId) {
        if (scheduleId == null || scheduleId <= 0) {
            throw new InvalidAttendanceRequestException("Schedule is required.");
        }
        return scheduleRepository.findByIdAndOrganizationId(scheduleId, organizationId)
                .orElseThrow(AttendanceNotFoundException::new);
    }

    public LeaveType requireLeaveType(Long organizationId, Long leaveTypeId) {
        if (leaveTypeId == null || leaveTypeId <= 0) {
            throw new InvalidAttendanceRequestException("Leave type is required.");
        }
        return leaveTypeRepository.findByIdAndOrganizationId(leaveTypeId, organizationId)
                .orElseThrow(AttendanceNotFoundException::new);
    }

    public ZoneId requireZone(String timeZoneId) {
        if (timeZoneId == null || timeZoneId.isBlank()) {
            throw new InvalidAttendanceRequestException("Organization timezone is required.");
        }
        try {
            if (!ZoneId.getAvailableZoneIds().contains(timeZoneId)) {
                throw new InvalidAttendanceRequestException("Invalid IANA timezone identifier.");
            }
            return ZoneId.of(timeZoneId);
        } catch (RuntimeException exception) {
            if (exception instanceof InvalidAttendanceRequestException invalid) {
                throw invalid;
            }
            throw new InvalidAttendanceRequestException("Invalid IANA timezone identifier.");
        }
    }

    public Set<DayOfWeek> parseWorkingDays(String workingDays) {
        if (workingDays == null || workingDays.isBlank()) {
            throw new InvalidAttendanceRequestException("Working days are required.");
        }
        String[] tokens = workingDays.split(",");
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String raw : tokens) {
            String token = raw.strip().toUpperCase(Locale.ROOT);
            if (!DAY_CODES.contains(token)) {
                throw new InvalidAttendanceRequestException("Invalid working day.");
            }
            days.add(switch (token) {
                case "MON" -> DayOfWeek.MONDAY;
                case "TUE" -> DayOfWeek.TUESDAY;
                case "WED" -> DayOfWeek.WEDNESDAY;
                case "THU" -> DayOfWeek.THURSDAY;
                case "FRI" -> DayOfWeek.FRIDAY;
                case "SAT" -> DayOfWeek.SATURDAY;
                default -> DayOfWeek.SUNDAY;
            });
        }
        if (days.isEmpty()) {
            throw new InvalidAttendanceRequestException("Working days are required.");
        }
        return days;
    }

    public String normalizeWorkingDays(String workingDays) {
        Set<DayOfWeek> days = parseWorkingDays(workingDays);
        List<String> ordered = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            String code = day.name().substring(0, 3);
            if (days.contains(day)) {
                ordered.add(code);
            }
        }
        return String.join(",", ordered);
    }

    public boolean isWorkingDay(LocalDate date, String workingDays) {
        return parseWorkingDays(workingDays).contains(date.getDayOfWeek());
    }

    public void validateVersion(Long expected, long actual) {
        if (expected == null || expected != actual) {
            throw new StaleAttendanceVersionException();
        }
    }

    public ScheduleWindow resolveWindow(
            Long organizationId, Long employeeId, LocalDate workDate, AttendanceSettings settings) {

        List<EmployeeScheduleAssignment> assignments =
                assignmentRepository.findEffectiveAssignments(organizationId, employeeId, workDate);

        return assignments.isEmpty()
                ? defaultWindow(settings) : toWindow(assignments.get(0));
    }

    /**
     * Batch equivalent of {@link #resolveWindow} for payroll periods. One query
     * loads every effective assignment and schedule, then each employee/date is
     * resolved from that snapshot without further database round trips.
     */
    public Map<Long, Map<LocalDate, ScheduleWindow>> resolveWindows(
            Long organizationId,
            Collection<Long> employeeIds,
            LocalDate from,
            LocalDate to,
            AttendanceSettings settings) {

        if (employeeIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, List<EmployeeScheduleAssignment>> assignmentsByEmployee = new HashMap<>();
        for (EmployeeScheduleAssignment assignment
                : assignmentRepository.findEffectiveAssignmentsForEmployees(
                        organizationId, employeeIds, from, to)) {
            assignmentsByEmployee.computeIfAbsent(
                    assignment.getEmployee().getId(), ignored -> new ArrayList<>()).add(assignment);
        }

        ScheduleWindow defaultWindow = defaultWindow(settings);
        Map<Long, Map<LocalDate, ScheduleWindow>> result = new LinkedHashMap<>();
        for (Long employeeId : employeeIds) {
            List<EmployeeScheduleAssignment> assignments =
                    assignmentsByEmployee.getOrDefault(employeeId, List.of());
            Map<LocalDate, ScheduleWindow> byDate = new LinkedHashMap<>();
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                EmployeeScheduleAssignment effective = null;
                for (EmployeeScheduleAssignment assignment : assignments) {
                    if (covers(assignment.getEffectiveFrom(), assignment.getEffectiveTo(), date)
                            && covers(assignment.getSchedule().getEffectiveFrom(),
                                    assignment.getSchedule().getEffectiveTo(), date)) {
                        effective = assignment;
                        break;
                    }
                }
                byDate.put(date, effective == null ? defaultWindow : toWindow(effective));
            }
            result.put(employeeId, byDate);
        }
        return result;
    }

    private static boolean covers(LocalDate from, LocalDate to, LocalDate date) {
        return !date.isBefore(from) && (to == null || !date.isAfter(to));
    }

    private ScheduleWindow toWindow(EmployeeScheduleAssignment assignment) {
        AttendanceSchedule schedule = assignment.getSchedule();
        return new ScheduleWindow(
                schedule.getName(),
                schedule.getStartTime(),
                schedule.getEndTime(),
                schedule.getBreakMinutes(),
                parseWorkingDays(schedule.getWorkingDays()),
                schedule.isOvernight(),
                true);
    }

    private ScheduleWindow defaultWindow(AttendanceSettings settings) {
        return new ScheduleWindow(
                "Organization default",
                settings.getDefaultStartTime(),
                settings.getDefaultEndTime(),
                settings.getDefaultBreakMinutes(),
                parseWorkingDays(settings.getDefaultWorkingDays()),
                false,
                false);
    }

    /**
     * Resolves the work date in the organization timezone. For overnight shifts,
     * early-morning punches belong to the previous calendar date.
     */
    public LocalDate resolveWorkDate(Instant occurredAt, ZoneId zone, ScheduleWindow window) {
        ZonedDateTime local = occurredAt.atZone(zone);
        LocalDate date = local.toLocalDate();
        AttendanceRequestValidator.boundedDate(date, "Work date");
        if (window.overnight()
                && local.toLocalTime().isBefore(LocalTime.NOON)
                && !window.startTime().isBefore(LocalTime.NOON)) {
            if (date.isEqual(AttendanceRequestValidator.MIN_DATE)) {
                throw new InvalidAttendanceRequestException("Work date is outside the supported range.");
            }
            return date.minusDays(1);
        }
        return date;
    }

    public Instant scheduledStart(LocalDate workDate, ScheduleWindow window, ZoneId zone) {
        return workDate.atTime(window.startTime()).atZone(zone).toInstant();
    }

    public Instant scheduledEnd(LocalDate workDate, ScheduleWindow window, ZoneId zone) {
        LocalDate endDate = workDate;
        if (window.endTime().isBefore(window.startTime())
                || (window.endTime().equals(window.startTime()) && window.overnight())) {
            if (workDate.isEqual(AttendanceRequestValidator.MAX_DATE)) {
                throw new InvalidAttendanceRequestException("Work date is outside the supported range.");
            }
            endDate = workDate.plusDays(1);
        }
        return endDate.atTime(window.endTime()).atZone(zone).toInstant();
    }

    public CalculationContext currentContext(
            Long organizationId, Long employeeId, LocalDate workDate, AttendanceSettings settings) {
        return new CalculationContext(
                requireZone(settings.getTimeZoneId()),
                resolveWindow(organizationId, employeeId, workDate, settings),
                settings.getGracePeriodMinutes(),
                settings.getCalculationPolicy());
    }

    /** Rebuilds the exact context captured on a daily row, or falls back for legacy rows. */
    public CalculationContext contextFor(
            DailyAttendance daily, AttendanceSettings settings) {

        if (daily.getCalculationTimeZoneId() != null
                && daily.getCalculationGraceMinutes() != null
                && daily.getCalculationPolicy() != null
                && daily.getCalculationBreakMinutes() != null
                && daily.getScheduleWorkingDays() != null
                && daily.getScheduleStartTime() != null
                && daily.getScheduleEndTime() != null) {

            ScheduleWindow window = new ScheduleWindow(
                    daily.getScheduleName() == null ? "Organization default" : daily.getScheduleName(),
                    daily.getScheduleStartTime(),
                    daily.getScheduleEndTime(),
                    daily.getCalculationBreakMinutes(),
                    parseWorkingDays(daily.getScheduleWorkingDays()),
                    Boolean.TRUE.equals(daily.getScheduleOvernight()),
                    daily.getScheduleName() != null
                            && !"Organization default".equals(daily.getScheduleName()));
            return new CalculationContext(
                    requireZone(daily.getCalculationTimeZoneId()),
                    window,
                    daily.getCalculationGraceMinutes(),
                    daily.getCalculationPolicy());
        }
        return new CalculationContext(
                requireZone(settings.getTimeZoneId()),
                resolveWindow(daily.getOrganization().getId(), daily.getEmployee().getId(),
                        daily.getWorkDate(), settings),
                settings.getGracePeriodMinutes(),
                settings.getCalculationPolicy());
    }

    public void captureSnapshot(DailyAttendance daily, CalculationContext context) {
        daily.captureCalculationSnapshot(
                context.zone().getId(),
                context.gracePeriodMinutes(),
                context.policy(),
                context.window().breakMinutes(),
                context.window().name(),
                joinWorkingDays(context.window().workingDays()),
                context.window().startTime(),
                context.window().endTime(),
                context.window().overnight());
    }

    private static String joinWorkingDays(Set<DayOfWeek> days) {
        List<String> ordered = new ArrayList<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            if (days.contains(day)) {
                ordered.add(day.name().substring(0, 3));
            }
        }
        return String.join(",", ordered);
    }

    /**
     * Pairs punches chronologically using the captured policy. Missing
     * check-outs remain INCOMPLETE; no time is invented.
     */
    public CalculationResult calculate(
            List<AttendanceEvent> events,
            ScheduleWindow window,
            LocalDate workDate,
            ZoneId zone,
            int gracePeriodMinutes,
            CalculationPolicy policy) {

        List<AttendanceEvent> ordered = new ArrayList<>(events);
        ordered.sort((left, right) -> {
            int byTime = left.getOccurredAt().compareTo(right.getOccurredAt());
            if (byTime != 0) {
                return byTime;
            }
            Long leftId = left.getId();
            Long rightId = right.getId();
            if (leftId == null || rightId == null) {
                return leftId == null ? (rightId == null ? 0 : 1) : -1;
            }
            return leftId.compareTo(rightId);
        });

        if (ordered.isEmpty()) {
            return new CalculationResult(false, null, null, null, 0, 0, window.breakMinutes());
        }

        Instant firstCheckIn = null;
        Instant lastCheckOut = null;
        Instant openCheckIn = null;
        long workedSeconds = 0;
        int pairs = 0;

        for (AttendanceEvent event : ordered) {
            if (pairs > 0 && !policy.allowsMultiplePairs()) {
                // Policies without multi-pair support (currently STANDARD) ignore
                // extra punch pairs rather than silently rewriting the first pair.
                break;
            }
            if (event.getEventType() == AttendanceEventType.CHECK_IN) {
                if (firstCheckIn == null) {
                    firstCheckIn = event.getOccurredAt();
                }
                openCheckIn = event.getOccurredAt();
                continue;
            }
            lastCheckOut = event.getOccurredAt();
            if (openCheckIn != null) {
                long seconds = Math.max(0, Duration.between(openCheckIn, event.getOccurredAt()).getSeconds());
                long breakSeconds = (long) window.breakMinutes() * 60;
                workedSeconds += Math.max(0, seconds - breakSeconds);
                pairs++;
                openCheckIn = null;
            }
        }

        Instant expectedStart = scheduledStart(workDate, window, zone);
        long lateMinutes = 0;
        if (firstCheckIn != null) {
            long lateSeconds = Duration.between(
                    expectedStart.plus(Duration.ofMinutes(gracePeriodMinutes)),
                    firstCheckIn).getSeconds();
            lateMinutes = Math.max(0, (lateSeconds + 59) / 60);
        }

        AttendanceStatus status;
        if (openCheckIn != null || pairs == 0) {
            status = AttendanceStatus.INCOMPLETE;
        } else if (lateMinutes > 0) {
            status = AttendanceStatus.LATE;
        } else {
            long scheduledMinutes = Duration.between(
                    expectedStart, scheduledEnd(workDate, window, zone)).toMinutes()
                    - window.breakMinutes();
            status = workedMinutes(workedSeconds) < scheduledMinutes / 2
                    ? AttendanceStatus.HALF_DAY
                    : AttendanceStatus.PRESENT;
        }

        int deductedBreakMinutes = AttendanceRequestValidator.boundedMinutes(
                (long) pairs * window.breakMinutes(), "Break duration");
        return new CalculationResult(
                true,
                status,
                firstCheckIn,
                lastCheckOut,
                workedMinutes(workedSeconds),
                lateMinutes,
                deductedBreakMinutes);
    }

    private static long workedMinutes(long seconds) {
        return (seconds + 59) / 60;
    }

    public void audit(
            Long organizationId,
            String entityType,
            Long entityId,
            AuditAction action,
            String actor,
            String detail) {

        AttendanceAuditRecord record = new AttendanceAuditRecord(
                organizationRef(organizationId),
                entityType,
                entityId,
                action,
                actor == null || actor.isBlank() ? "organization-admin" : actor,
                detail == null ? "" : detail.length() > 1000 ? detail.substring(0, 1000) : detail);
        auditRecordRepository.save(record);
    }

    public void validateScheduleTimes(
            LocalTime startTime, LocalTime endTime, int breakMinutes, boolean overnight) {

        if (startTime == null || endTime == null) {
            throw new InvalidAttendanceRequestException("Start time and end time are required.");
        }
        if (!overnight && !endTime.isAfter(startTime)) {
            throw new InvalidAttendanceRequestException(
                    "End time must be after start time unless the schedule is overnight.");
        }
        if (breakMinutes < 0) {
            throw new InvalidAttendanceRequestException("Break duration must not be negative.");
        }
        boolean wrapsMidnight = endTime.isBefore(startTime) || endTime.equals(startTime);
        if (overnight != wrapsMidnight) {
            throw new InvalidAttendanceRequestException(
                    "Overnight must match a schedule that ends at or before its start time.");
        }
    }

    /** Used by correction history and audit lookups to avoid accidental cross-tenant ids. */
    public void requireNonNullId(Long id) {
        if (id == null || id <= 0) {
            throw new AttendanceNotFoundException();
        }
    }

    /** Kept for callers that need the full day code list for validation messages. */
    public static List<String> supportedDayCodes() {
        return Arrays.asList("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    }
}
