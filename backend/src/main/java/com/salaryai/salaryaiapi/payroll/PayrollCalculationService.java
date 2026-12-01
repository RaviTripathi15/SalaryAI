package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport;
import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport.ScheduleWindow;
import com.salaryai.salaryaiapi.attendance.AttendanceSettings;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendance;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.attendance.Holiday;
import com.salaryai.salaryaiapi.attendance.HolidayRepository;
import com.salaryai.salaryaiapi.attendance.LeaveRequest;
import com.salaryai.salaryaiapi.attendance.LeaveRequestRepository;
import com.salaryai.salaryaiapi.attendance.LeaveStatus;
import com.salaryai.salaryaiapi.attendance.LeaveType;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.payroll.exception.InvalidPayrollRequestException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds payroll figures from the authoritative Attendance module and
 * effective-dated salary configurations. Preview is read-only; finalization
 * uses pessimistic reads after the shared advisory locks have been acquired.
 */
@Service
@Transactional(readOnly = true)
public class PayrollCalculationService {

    public static final String FORMULA_DESCRIPTION =
            "Each salary segment is prorated by its chargeable attendance units: "
                    + "prorated amount = monthly amount x chargeable units / attendance units per month. "
                    + "Gross = prorated basic salary + prorated configured earnings; "
                    + "unpaid absence deduction = monthly basic salary x unpaid absence units / divisor; "
                    + "net = gross - prorated configured deductions - unpaid absence deduction. "
                    + "Employment joining days are included, deactivation days are excluded, and "
                    + "approved paid leave is payable while approved unpaid leave is not. "
                    + "No statutory or country-specific rule is applied.";

    private static final BigDecimal ONE = BigDecimal.ONE.setScale(2);
    private static final BigDecimal HALF = new BigDecimal("0.50");
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final LocalDate OPEN_ENDED =
            PayrollValidator.MAX_DATE.plusDays(1);

    private final EmployeeRepository employeeRepository;
    private final SalaryConfigurationRepository configurationRepository;
    private final SalaryComponentRepository componentRepository;
    private final AttendanceSettingsRepository settingsRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final HolidayRepository holidayRepository;
    private final AttendanceDomainSupport domainSupport;

    public PayrollCalculationService(
            EmployeeRepository employeeRepository,
            SalaryConfigurationRepository configurationRepository,
            SalaryComponentRepository componentRepository,
            AttendanceSettingsRepository settingsRepository,
            DailyAttendanceRepository dailyAttendanceRepository,
            LeaveRequestRepository leaveRequestRepository,
            HolidayRepository holidayRepository,
            AttendanceDomainSupport domainSupport) {

        this.employeeRepository = employeeRepository;
        this.configurationRepository = configurationRepository;
        this.componentRepository = componentRepository;
        this.settingsRepository = settingsRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.holidayRepository = holidayRepository;
        this.domainSupport = domainSupport;
    }

    public PeriodCalculation calculate(Long organizationId, int year, int month) {
        return calculateInternal(organizationId, year, month, false);
    }

    /** Must be called only after the organization and salary-config locks are held. */
    @Transactional(propagation = Propagation.MANDATORY)
    public PeriodCalculation calculateForFinalization(Long organizationId, int year, int month) {
        return calculateInternal(organizationId, year, month, true);
    }

    /** Employee ids in deterministic lock order; does not read salary configuration. */
    public List<Long> eligibleEmployeeIds(Long organizationId, int year, int month) {
        PayrollValidator.yearMonth(year, month);
        YearMonth yearMonth = YearMonth.of(year, month);
        return employmentWindows(organizationId, yearMonth.atDay(1), yearMonth.atEndOfMonth())
                .keySet().stream().sorted().toList();
    }

    private PeriodCalculation calculateInternal(
            Long organizationId, int year, int month, boolean forUpdate) {

        PayrollValidator.yearMonth(year, month);
        YearMonth yearMonth = YearMonth.of(year, month);
        LocalDate from = yearMonth.atDay(1);
        LocalDate to = yearMonth.atEndOfMonth();

        AttendanceSettings settings = settingsRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new InvalidPayrollRequestException(
                        "Attendance settings are required before payroll can be calculated."));

        Map<Long, EmploymentWindow> windows = employmentWindows(organizationId, from, to);
        List<Employee> employees = windows.values().stream()
                .map(EmploymentWindow::employee)
                .sorted(Comparator.comparing(Employee::getId))
                .toList();

        List<Long> employeeIds = employees.stream().map(Employee::getId).toList();
        Map<Long, Map<LocalDate, DailyAttendance>> dailyByEmployee = new HashMap<>();
        if (!employeeIds.isEmpty()) {
            for (DailyAttendance daily : dailyAttendanceRepository
                    .findAllByOrganizationIdAndEmployeeIdInAndWorkDateBetween(
                            organizationId, employeeIds, from, to)) {
                dailyByEmployee
                        .computeIfAbsent(daily.getEmployee().getId(), ignored -> new HashMap<>())
                        .put(daily.getWorkDate(), daily);
            }
        }

        Map<Long, List<LeaveRequest>> leavesByEmployee = new HashMap<>();
        if (!employeeIds.isEmpty()) {
            for (LeaveRequest leave : leaveRequestRepository.findApprovedInRange(
                    organizationId, employeeIds, LeaveStatus.APPROVED, from, to)) {
                leavesByEmployee.computeIfAbsent(
                        leave.getEmployee().getId(), ignored -> new ArrayList<>()).add(leave);
            }
        }

        Set<LocalDate> holidays = new HashSet<>();
        holidayRepository.findAllByOrganizationIdOrderByHolidayDateAsc(organizationId)
                .stream()
                .map(Holiday::getHolidayDate)
                .filter(date -> !date.isBefore(from) && !date.isAfter(to))
                .forEach(holidays::add);

        List<String> periodWarnings = new ArrayList<>();
        LocalDate lockThrough = settings.getPayrollLockThrough();
        if (lockThrough == null || lockThrough.isBefore(to)) {
            periodWarnings.add("ATTENDANCE_NOT_LOCKED_THROUGH_PERIOD_END");
        }

        Map<Long, List<SalaryConfiguration>> configurationsByEmployee =
                loadConfigurationsByEmployee(
                        organizationId, employeeIds, from, to, forUpdate);
        Map<Long, Map<Long, List<SalaryComponent>>> componentsByEmployee =
                loadComponentsByEmployee(organizationId, configurationsByEmployee, forUpdate);
        Map<Long, Map<LocalDate, ScheduleWindow>> scheduleWindowsByEmployee =
                domainSupport.resolveWindows(organizationId, employeeIds, from, to, settings);

        List<EmployeeCalculation> calculations = new ArrayList<>();
        for (Long employeeId : employeeIds) {
            EmploymentWindow window = windows.get(employeeId);
            calculations.add(calculateEmployee(
                    window.employee(),
                    window,
                    settings,
                    dailyByEmployee.getOrDefault(employeeId, Map.of()),
                    leavesByEmployee.getOrDefault(employeeId, List.of()),
                    holidays,
                    configurationsByEmployee.getOrDefault(employeeId, List.of()),
                    componentsByEmployee.getOrDefault(employeeId, Map.of()),
                    scheduleWindowsByEmployee.getOrDefault(employeeId, Map.of())));
        }

        return new PeriodCalculation(
                year, month, lockThrough, calculations.size(),
                List.copyOf(calculations), List.copyOf(periodWarnings));
    }

    private EmployeeCalculation calculateEmployee(
            Employee employee,
            EmploymentWindow window,
            AttendanceSettings settings,
            Map<LocalDate, DailyAttendance> dailyRecords,
            List<LeaveRequest> approvedLeaves,
            Set<LocalDate> holidays,
            List<SalaryConfiguration> periodConfigurations,
            Map<Long, List<SalaryComponent>> componentsByConfiguration,
            Map<LocalDate, ScheduleWindow> effectiveWindows) {

        Set<String> errors = new LinkedHashSet<>();
        Set<String> warnings = new LinkedHashSet<>();
        Map<AttendanceStatus, Long> statusCounts = new EnumMap<>(AttendanceStatus.class);
        BigDecimal payable = ZERO;
        BigDecimal unpaid = ZERO;
        BigDecimal paidLeave = ZERO;
        BigDecimal unpaidLeave = ZERO;

        Map<LocalDate, List<LeaveRequest>> leavesByDate = new HashMap<>();
        for (LeaveRequest leave : approvedLeaves) {
            for (LocalDate date = leave.getStartDate();
                 !date.isAfter(leave.getEndDate()); date = date.plusDays(1)) {
                if (window.contains(date)) {
                    leavesByDate.computeIfAbsent(date, ignored -> new ArrayList<>()).add(leave);
                }
            }
        }

        List<SalaryConfiguration> configurations =
                filterConfigurationsForWindow(periodConfigurations, window);
        List<MutableSegment> mutableSegments = buildSegments(
                window, configurations, componentsByConfiguration, errors, warnings);

        LocalDate date = window.fromInclusive();
        while (date.isBefore(window.toExclusive())) {
            DailyAttendance daily = dailyRecords.get(date);
            // Daily rows carry their own schedule snapshot; synthesized dates use
            // the organization schedule effective at calculation time.
            boolean workingDay = daily != null
                    ? domainSupport.contextFor(daily, settings)
                            .window().workingDays().contains(date.getDayOfWeek())
                    : Objects.requireNonNull(
                            effectiveWindows.get(date),
                            "Missing effective schedule window for payroll date " + date)
                            .workingDays().contains(date.getDayOfWeek());
            List<LeaveRequest> dayLeaves = leavesByDate.getOrDefault(date, List.of());
            boolean holiday = holidays.contains(date);

            AttendanceStatus status;
            BigDecimal dayPayable = ZERO;
            BigDecimal dayUnpaid = ZERO;
            BigDecimal dayPaidLeave = ZERO;
            BigDecimal dayUnpaidLeave = ZERO;

            if (daily != null) {
                status = daily.getStatus();
                switch (status) {
                    case PRESENT, LATE -> dayPayable = ONE;
                    case HALF_DAY -> {
                        dayPayable = HALF;
                        dayUnpaid = HALF;
                    }
                    case ABSENT -> dayUnpaid = ONE;
                    case INCOMPLETE -> {
                        dayUnpaid = ONE;
                        errors.add("INCOMPLETE_ATTENDANCE_RECORDS");
                    }
                    case HOLIDAY -> {
                        if (workingDay) {
                            dayPayable = ONE;
                        }
                    }
                    case WEEK_OFF -> {
                        // Outside the monthly attendance-unit divisor.
                    }
                    case ON_LEAVE -> {
                        if (dayLeaves.size() != 1) {
                            errors.add(dayLeaves.isEmpty()
                                    ? "ON_LEAVE_WITHOUT_APPROVED_LEAVE"
                                    : "CONFLICTING_APPROVED_LEAVES");
                            if (workingDay) {
                                dayUnpaid = ONE;
                            }
                        }
                        if (workingDay && dayLeaves.size() == 1) {
                            LeaveType leaveType = dayLeaves.get(0).getLeaveType();
                            if (leaveType != null && Boolean.TRUE.equals(leaveType.isPaid())) {
                                dayPayable = ONE;
                                dayPaidLeave = ONE;
                            } else {
                                dayUnpaid = ONE;
                                dayUnpaidLeave = ONE;
                            }
                        }
                    }
                    default -> throw new IllegalStateException(
                            "Unhandled attendance status: " + status);
                }
            } else if (holiday) {
                status = AttendanceStatus.HOLIDAY;
                if (workingDay) {
                    dayPayable = ONE;
                }
            } else if (!dayLeaves.isEmpty() && workingDay) {
                status = AttendanceStatus.ON_LEAVE;
                if (dayLeaves.size() == 1) {
                    LeaveType leaveType = dayLeaves.get(0).getLeaveType();
                    if (leaveType != null && Boolean.TRUE.equals(leaveType.isPaid())) {
                        dayPayable = ONE;
                        dayPaidLeave = ONE;
                    } else {
                        dayUnpaid = ONE;
                        dayUnpaidLeave = ONE;
                    }
                } else {
                    errors.add("CONFLICTING_APPROVED_LEAVES");
                    dayUnpaid = ONE;
                }
            } else if (workingDay) {
                status = AttendanceStatus.ABSENT;
                dayUnpaid = ONE;
                errors.add("MISSING_DAILY_ATTENDANCE_RECORDS");
            } else {
                status = AttendanceStatus.WEEK_OFF;
            }

            for (MutableSegment segment : mutableSegments) {
                if (!segment.contains(date)) {
                    continue;
                }
                segment.payableUnits = segment.payableUnits.add(dayPayable);
                segment.unpaidAbsenceUnits = segment.unpaidAbsenceUnits.add(dayUnpaid);
                segment.chargeableUnits = segment.chargeableUnits.add(
                        dayPayable.add(dayUnpaid));
                segment.paidLeaveUnits = segment.paidLeaveUnits.add(dayPaidLeave);
                segment.unpaidLeaveUnits = segment.unpaidLeaveUnits.add(dayUnpaidLeave);
            }

            statusCounts.merge(status, 1L, Long::sum);
            payable = payable.add(dayPayable);
            unpaid = unpaid.add(dayUnpaid);
            paidLeave = paidLeave.add(dayPaidLeave);
            unpaidLeave = unpaidLeave.add(dayUnpaidLeave);
            date = date.plusDays(1);
        }

        if (unpaidLeave.signum() > 0) {
            warnings.add("UNPAID_LEAVE_DEDUCTED");
        }

        List<SalarySegment> segments = new ArrayList<>();
        List<PayrollCalculator.Result> results = new ArrayList<>();
        List<PayrollCalculator.Component> earnings = new ArrayList<>();
        List<PayrollCalculator.Component> deductions = new ArrayList<>();
        for (MutableSegment mutable : mutableSegments) {
            List<PayrollCalculator.Component> segmentEarnings =
                    proratedComponents(mutable.monthlyEarnings, mutable.chargeableUnits,
                            mutable.configuration.getAttendanceUnitsPerMonth());
            List<PayrollCalculator.Component> segmentDeductions =
                    proratedComponents(mutable.monthlyDeductions, mutable.chargeableUnits,
                            mutable.configuration.getAttendanceUnitsPerMonth());
            PayrollCalculator.Result result;
            try {
                result = PayrollCalculator.calculateProrated(new PayrollCalculator.SegmentInput(
                        mutable.configuration.getBasicSalary(),
                        mutable.configuration.getAttendanceUnitsPerMonth(),
                        mutable.chargeableUnits,
                        mutable.payableUnits,
                        mutable.unpaidAbsenceUnits,
                        mutable.monthlyEarnings,
                        mutable.monthlyDeductions));
            } catch (IllegalArgumentException exception) {
                mutable.errors.add("INVALID_PAYROLL_UNITS");
                result = new PayrollCalculator.Result(
                        ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, List.of());
            }
            promoteResultWarnings(mutable.warnings, mutable.errors, result);
            checkStoredAmounts(mutable.errors, result);

            segments.add(new SalarySegment(
                    mutable.sequence, mutable.fromInclusive, mutable.toExclusive,
                    mutable.configuration, mutable.configurationVersion,
                    mutable.chargeableUnits, mutable.payableUnits, mutable.unpaidAbsenceUnits,
                    mutable.paidLeaveUnits, mutable.unpaidLeaveUnits,
                    result, segmentEarnings, segmentDeductions,
                    List.copyOf(new LinkedHashSet<>(mutable.warnings)),
                    List.copyOf(new LinkedHashSet<>(mutable.errors))));
            results.add(result);
            earnings.addAll(segmentEarnings);
            deductions.addAll(segmentDeductions);
            warnings.addAll(mutable.warnings);
            errors.addAll(mutable.errors);
        }

        PayrollCalculator.Result aggregate =
                PayrollCalculator.sum(results, List.copyOf(mutableDayWarnings(errors, warnings)));
        SalaryConfiguration primary = segments.isEmpty() ? null : segments.get(0).configuration();

        return new EmployeeCalculation(
                employee,
                primary,
                window,
                List.copyOf(segments),
                payable.setScale(2),
                unpaid.setScale(2),
                paidLeave.setScale(2),
                unpaidLeave.setScale(2),
                aggregate,
                List.copyOf(earnings),
                List.copyOf(deductions),
                statusCountsByName(statusCounts),
                List.copyOf(new LinkedHashSet<>(warnings)),
                List.copyOf(new LinkedHashSet<>(errors)));
    }

    private Map<Long, List<SalaryConfiguration>> loadConfigurationsByEmployee(
            Long organizationId,
            Collection<Long> employeeIds,
            LocalDate from,
            LocalDate to,
            boolean forUpdate) {

        if (employeeIds.isEmpty()) {
            return Map.of();
        }
        List<SalaryConfiguration> configurations = forUpdate
                ? configurationRepository.findActiveCoveringForEmployeesForUpdate(
                        organizationId, employeeIds, from, to)
                : configurationRepository.findActiveCoveringForEmployees(
                        organizationId, employeeIds, from, to);

        Map<Long, List<SalaryConfiguration>> result = new LinkedHashMap<>();
        for (SalaryConfiguration configuration : configurations) {
            result.computeIfAbsent(
                    configuration.getEmployee().getId(), ignored -> new ArrayList<>())
                    .add(configuration);
        }
        return result;
    }

    private Map<Long, Map<Long, List<SalaryComponent>>> loadComponentsByEmployee(
            Long organizationId,
            Map<Long, List<SalaryConfiguration>> configurationsByEmployee,
            boolean forUpdate) {

        List<Long> configurationIds = configurationsByEmployee.values().stream()
                .flatMap(List::stream)
                .map(SalaryConfiguration::getId)
                .distinct()
                .sorted()
                .toList();
        if (configurationIds.isEmpty()) {
            return Map.of();
        }

        List<SalaryComponent> components = forUpdate
                ? componentRepository.findByConfigurationIdsInOrderForUpdate(
                        organizationId, configurationIds)
                : componentRepository.findByConfigurationIdsInOrder(
                        organizationId, configurationIds);

        Map<Long, List<SalaryComponent>> byConfiguration = new LinkedHashMap<>();
        for (SalaryComponent component : components) {
            byConfiguration.computeIfAbsent(
                    component.getConfiguration().getId(), ignored -> new ArrayList<>())
                    .add(component);
        }

        Map<Long, Map<Long, List<SalaryComponent>>> result = new LinkedHashMap<>();
        for (Map.Entry<Long, List<SalaryConfiguration>> entry
                : configurationsByEmployee.entrySet()) {

            Set<Long> employeeConfigurationIds = new HashSet<>();
            for (SalaryConfiguration configuration : entry.getValue()) {
                employeeConfigurationIds.add(configuration.getId());
            }
            Map<Long, List<SalaryComponent>> forEmployee = new LinkedHashMap<>();
            for (Map.Entry<Long, List<SalaryComponent>> componentEntry
                    : byConfiguration.entrySet()) {
                if (employeeConfigurationIds.contains(componentEntry.getKey())) {
                    forEmployee.put(componentEntry.getKey(), componentEntry.getValue());
                }
            }
            result.put(entry.getKey(), forEmployee);
        }
        return result;
    }

    private static List<SalaryConfiguration> filterConfigurationsForWindow(
            List<SalaryConfiguration> periodConfigurations, EmploymentWindow window) {

        LocalDate from = window.fromInclusive();
        LocalDate to = window.toExclusive().minusDays(1);
        return periodConfigurations.stream()
                .filter(config -> !config.getEffectiveFrom().isAfter(to))
                .filter(config -> config.getEffectiveTo() == null
                        || !config.getEffectiveTo().isBefore(from))
                .sorted(Comparator.comparing(SalaryConfiguration::getEffectiveFrom)
                        .thenComparing(SalaryConfiguration::getId))
                .toList();
    }

    private List<MutableSegment> buildSegments(
            EmploymentWindow window,
            List<SalaryConfiguration> configurations,
            Map<Long, List<SalaryComponent>> componentsByConfiguration,
            Set<String> errors,
            Set<String> warnings) {

        if (configurations.isEmpty()) {
            errors.add("MISSING_SALARY_CONFIGURATION");
            return List.of();
        }

        String currency = configurations.get(0).getCurrency();
        for (SalaryConfiguration configuration : configurations) {
            if (!currency.equals(configuration.getCurrency())) {
                errors.add("INCONSISTENT_CURRENCY");
            }
            for (SalaryComponent component :
                    componentsByConfiguration.getOrDefault(configuration.getId(), List.of())) {
                if (component.getAmount() == null || component.getAmount().signum() < 0) {
                    errors.add("INVALID_SALARY_COMPONENT_AMOUNT");
                }
                if (component.getAmount() != null
                        && component.getAmount().compareTo(PayrollCalculator.MAX_DATABASE_MONEY) > 0) {
                    errors.add("AMOUNT_OVERFLOW");
                }
            }
        }

        LocalDate cursor = window.fromInclusive();
        List<MutableSegment> segments = new ArrayList<>();
        int sequence = 1;
        for (SalaryConfiguration configuration : configurations) {
            LocalDate segmentFrom = max(window.fromInclusive(), configuration.getEffectiveFrom());
            LocalDate configurationEnd = configuration.getEffectiveTo() == null
                    ? OPEN_ENDED : configuration.getEffectiveTo().plusDays(1);
            LocalDate segmentToExclusive = min(window.toExclusive(), configurationEnd);
            if (!segmentFrom.isBefore(segmentToExclusive)) {
                continue;
            }
            if (segmentFrom.isAfter(cursor)) {
                errors.add("SALARY_CONFIGURATION_GAP");
            } else if (segmentFrom.isBefore(cursor)) {
                errors.add("OVERLAPPING_SALARY_CONFIGURATION");
            }
            List<SalaryComponent> components =
                    componentsByConfiguration.getOrDefault(configuration.getId(), List.of());
            segments.add(new MutableSegment(
                    sequence++, segmentFrom, segmentToExclusive, configuration,
                    configuration.getVersion() == null ? 0L : configuration.getVersion(),
                    components.stream()
                            .filter(component -> component.getType() == SalaryComponentType.EARNING)
                            .map(component -> new PayrollCalculator.Component(
                                    component.getName(), component.getAmount()))
                            .toList(),
                    components.stream()
                            .filter(component -> component.getType() == SalaryComponentType.DEDUCTION)
                            .map(component -> new PayrollCalculator.Component(
                                    component.getName(), component.getAmount()))
                            .toList()));
            cursor = max(cursor, segmentToExclusive);
        }
        if (cursor.isBefore(window.toExclusive())) {
            errors.add("SALARY_CONFIGURATION_GAP");
        }
        return segments;
    }

    private List<PayrollCalculator.Component> proratedComponents(
            List<PayrollCalculator.Component> monthlyComponents,
            BigDecimal chargeableUnits,
            int divisor) {

        List<PayrollCalculator.Component> result = new ArrayList<>();
        for (PayrollCalculator.Component component : monthlyComponents) {
            BigDecimal amount = component.amount() == null
                    ? ZERO : PayrollCalculator.money(component.amount());
            BigDecimal prorated = amount.multiply(chargeableUnits)
                    .divide(BigDecimal.valueOf(divisor), 2, RoundingMode.HALF_UP)
                    .setScale(2);
            result.add(new PayrollCalculator.Component(component.name(), prorated));
        }
        return List.copyOf(result);
    }

    private static void promoteResultWarnings(
            Set<String> warnings, Set<String> errors, PayrollCalculator.Result result) {

        for (String warning : result.warnings()) {
            if ("PAYABLE_UNITS_EXCEED_DIVISOR".equals(warning)) {
                warnings.add(warning);
            } else {
                errors.add(warning);
            }
        }
    }

    private static void checkStoredAmounts(
            Set<String> errors, PayrollCalculator.Result result) {

        BigDecimal[] amounts = {
                result.basicSalary(), result.totalEarnings(), result.grossEarnings(),
                result.unpaidAbsenceDeduction(), result.totalDeductions(), result.netPayable()
        };
        for (BigDecimal amount : amounts) {
            if (amount == null || amount.abs().compareTo(PayrollCalculator.MAX_DATABASE_MONEY) > 0) {
                errors.add("AMOUNT_OVERFLOW");
            }
        }
    }

    private static List<String> mutableDayWarnings(Set<String> errors, Set<String> warnings) {
        // Segment warnings are already merged into the employee warning set.
        return warnings.stream()
                .filter(warning -> !errors.contains(warning))
                .toList();
    }

    private static Map<String, Long> statusCountsByName(
            Map<AttendanceStatus, Long> statusCounts) {

        Map<String, Long> result = new LinkedHashMap<>();
        for (Map.Entry<AttendanceStatus, Long> entry : statusCounts.entrySet()) {
            result.put(entry.getKey().name(), entry.getValue());
        }
        return Map.copyOf(result);
    }

    private Map<Long, EmploymentWindow> employmentWindows(
            Long organizationId, LocalDate monthStart, LocalDate monthEnd) {

        Map<Long, EmploymentWindow> result = new LinkedHashMap<>();
        for (Employee employee : employeeRepository.findAllByOrganizationId(organizationId)) {
            EmploymentWindow window = employmentWindow(employee, monthStart, monthEnd);
            if (window != null) {
                result.put(employee.getId(), window);
            }
        }
        if (result.size() > PayrollValidator.MAX_EMPLOYEES_PER_PERIOD) {
            throw new InvalidPayrollRequestException(
                    "Payroll periods support at most "
                            + PayrollValidator.MAX_EMPLOYEES_PER_PERIOD + " employees.");
        }
        return result;
    }

    private static EmploymentWindow employmentWindow(
            Employee employee, LocalDate monthStart, LocalDate monthEnd) {

        if (employee.getEmploymentStatus() != EmploymentStatus.ACTIVE
                && employee.getDeactivatedAt() == null) {
            return null;
        }
        LocalDate from = employee.getJoiningDate() == null
                ? monthStart : max(monthStart, employee.getJoiningDate());
        LocalDate toExclusive = monthEnd.plusDays(1);
        if (employee.getDeactivatedAt() != null) {
            toExclusive = min(toExclusive, employee.getDeactivatedAt().toLocalDate());
        }
        if (!from.isBefore(toExclusive)) {
            return null;
        }
        return new EmploymentWindow(employee, from, toExclusive);
    }

    private static LocalDate max(LocalDate left, LocalDate right) {
        return left.isAfter(right) ? left : right;
    }

    private static LocalDate min(LocalDate left, LocalDate right) {
        return left.isBefore(right) ? left : right;
    }

    /** Inclusive start and exclusive end of an employee's payable service in a month. */
    public record EmploymentWindow(
            Employee employee,
            LocalDate fromInclusive,
            LocalDate toExclusive) {

        public boolean contains(LocalDate date) {
            return !date.isBefore(fromInclusive) && date.isBefore(toExclusive);
        }
    }

    public record SalarySegment(
            int sequence,
            LocalDate fromInclusive,
            LocalDate toExclusive,
            SalaryConfiguration configuration,
            long configurationVersion,
            BigDecimal chargeableUnits,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            BigDecimal paidLeaveUnits,
            BigDecimal unpaidLeaveUnits,
            PayrollCalculator.Result result,
            List<PayrollCalculator.Component> earnings,
            List<PayrollCalculator.Component> deductions,
            List<String> warnings,
            List<String> errors) {
    }

    public record PeriodCalculation(
            int year,
            int month,
            LocalDate attendancePayrollLockThrough,
            int employeeCount,
            List<EmployeeCalculation> employees,
            List<String> periodWarnings) {

        public boolean hasBlockingErrors() {
            return employees.stream().anyMatch(employee -> !employee.errors().isEmpty());
        }
    }

    public record EmployeeCalculation(
            Employee employee,
            SalaryConfiguration configuration,
            EmploymentWindow employmentWindow,
            List<SalarySegment> segments,
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            BigDecimal paidLeaveUnits,
            BigDecimal unpaidLeaveUnits,
            PayrollCalculator.Result result,
            List<PayrollCalculator.Component> earnings,
            List<PayrollCalculator.Component> deductions,
            Map<String, Long> statusCounts,
            List<String> warnings,
            List<String> errors) {
    }

    private static final class MutableSegment {
        private final int sequence;
        private final LocalDate fromInclusive;
        private final LocalDate toExclusive;
        private final SalaryConfiguration configuration;
        private final long configurationVersion;
        private final List<PayrollCalculator.Component> monthlyEarnings;
        private final List<PayrollCalculator.Component> monthlyDeductions;
        private final Set<String> warnings = new LinkedHashSet<>();
        private final Set<String> errors = new LinkedHashSet<>();
        private BigDecimal chargeableUnits = ZERO;
        private BigDecimal payableUnits = ZERO;
        private BigDecimal unpaidAbsenceUnits = ZERO;
        private BigDecimal paidLeaveUnits = ZERO;
        private BigDecimal unpaidLeaveUnits = ZERO;

        private MutableSegment(
                int sequence,
                LocalDate fromInclusive,
                LocalDate toExclusive,
                SalaryConfiguration configuration,
                long configurationVersion,
                List<PayrollCalculator.Component> monthlyEarnings,
                List<PayrollCalculator.Component> monthlyDeductions) {

            this.sequence = sequence;
            this.fromInclusive = fromInclusive;
            this.toExclusive = toExclusive;
            this.configuration = configuration;
            this.configurationVersion = configurationVersion;
            this.monthlyEarnings = monthlyEarnings;
            this.monthlyDeductions = monthlyDeductions;
        }

        private boolean contains(LocalDate date) {
            return !date.isBefore(fromInclusive) && date.isBefore(toExclusive);
        }
    }
}
