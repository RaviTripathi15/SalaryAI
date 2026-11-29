package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport;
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
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.payroll.exception.InvalidPayrollRequestException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds payroll figures from the authoritative Attendance module and
 * effective-dated salary configurations. Preview is read-only.
 */
@Service
@Transactional(readOnly = true)
public class PayrollCalculationService {

    public static final String FORMULA_DESCRIPTION =
            "Gross = basic salary + configured earnings; unpaid absence deduction = "
                    + "basic salary x unpaid absence units / attendance units per month; "
                    + "net = gross - configured deductions - unpaid absence deduction. "
                    + "No statutory or country-specific rule is applied.";

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final EmployeeRepository employeeRepository;
    private final SalaryConfigurationRepository configurationRepository;
    private final AttendanceSettingsRepository settingsRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final HolidayRepository holidayRepository;
    private final AttendanceDomainSupport domainSupport;

    public PayrollCalculationService(
            EmployeeRepository employeeRepository,
            SalaryConfigurationRepository configurationRepository,
            AttendanceSettingsRepository settingsRepository,
            DailyAttendanceRepository dailyAttendanceRepository,
            LeaveRequestRepository leaveRequestRepository,
            HolidayRepository holidayRepository,
            AttendanceDomainSupport domainSupport) {

        this.employeeRepository = employeeRepository;
        this.configurationRepository = configurationRepository;
        this.settingsRepository = settingsRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.leaveRequestRepository = leaveRequestRepository;
        this.holidayRepository = holidayRepository;
        this.domainSupport = domainSupport;
    }

    public PeriodCalculation calculate(Long organizationId, int year, int month) {
        PayrollValidator.yearMonth(year, month);
        YearMonth yearMonth = YearMonth.of(year, month);
        LocalDate from = yearMonth.atDay(1);
        LocalDate to = yearMonth.atEndOfMonth();

        AttendanceSettings settings = settingsRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new InvalidPayrollRequestException(
                        "Attendance settings are required before payroll can be calculated."));

        List<Employee> employees = eligibleEmployees(organizationId, to);
        List<Long> employeeIds = employees.stream().map(Employee::getId).toList();

        Map<Long, Map<LocalDate, DailyAttendance>> dailyByEmployee =
                new HashMap<>();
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

        List<EmployeeCalculation> calculations = new ArrayList<>();
        for (Employee employee : employees) {
            calculations.add(calculateEmployee(
                    organizationId, employee, from, to, settings,
                    dailyByEmployee.getOrDefault(employee.getId(), Map.of()),
                    leavesByEmployee.getOrDefault(employee.getId(), List.of()),
                    holidays));
        }

        return new PeriodCalculation(
                year, month, lockThrough, employees.size(),
                List.copyOf(calculations), List.copyOf(periodWarnings));
    }

    private EmployeeCalculation calculateEmployee(
            Long organizationId,
            Employee employee,
            LocalDate from,
            LocalDate to,
            AttendanceSettings settings,
            Map<LocalDate, DailyAttendance> dailyRecords,
            List<LeaveRequest> approvedLeaves,
            Set<LocalDate> holidays) {

        List<String> errors = new ArrayList<>();
        List<SalaryConfiguration> configurations = configurationRepository
                .findAllByOrganizationIdAndEmployeeIdOrderByEffectiveFromDesc(
                        organizationId, employee.getId())
                .stream()
                .filter(SalaryConfiguration::isActive)
                .filter(config -> !config.getEffectiveFrom().isAfter(from)
                        && (config.getEffectiveTo() == null || !config.getEffectiveTo().isBefore(to)))
                .toList();

        if (configurations.isEmpty()) {
            errors.add("MISSING_SALARY_CONFIGURATION");
        } else if (configurations.size() > 1) {
            errors.add("OVERLAPPING_SALARY_CONFIGURATION");
        }

        Map<AttendanceStatus, Long> statusCounts = new EnumMap<>(AttendanceStatus.class);
        BigDecimal payable = ZERO;
        BigDecimal unpaid = ZERO;
        int missingRecords = 0;

        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            AttendanceStatus status;
            DailyAttendance daily = dailyRecords.get(date);
            if (daily != null) {
                status = daily.getStatus();
            } else {
                boolean workingDay = domainSupport
                        .resolveWindow(organizationId, employee.getId(), date, settings)
                        .workingDays()
                        .contains(date.getDayOfWeek());
                if (!workingDay) {
                    status = AttendanceStatus.WEEK_OFF;
                } else if (holidays.contains(date)) {
                    status = AttendanceStatus.HOLIDAY;
                } else if (covers(approvedLeaves, date)) {
                    status = AttendanceStatus.ON_LEAVE;
                } else {
                    status = AttendanceStatus.ABSENT;
                    missingRecords++;
                }
            }

            statusCounts.merge(status, 1L, Long::sum);
            switch (status) {
                case PRESENT, LATE -> payable = payable.add(ONE);
                case HALF_DAY -> {
                    payable = payable.add(HALF);
                    unpaid = unpaid.add(HALF);
                }
                case ABSENT, INCOMPLETE -> unpaid = unpaid.add(ONE);
                case ON_LEAVE, HOLIDAY -> {
                    // Approved leave and holidays on working days remain payable.
                    payable = payable.add(ONE);
                }
                case WEEK_OFF -> {
                    // Weekends are outside the monthly attendance-unit divisor.
                }
                default -> throw new IllegalStateException("Unhandled attendance status: " + status);
            }
        }

        List<String> warnings = new ArrayList<>();
        if (missingRecords > 0) {
            warnings.add("MISSING_DAILY_ATTENDANCE_RECORDS");
        }

        List<PayrollCalculator.Component> earnings = List.of();
        List<PayrollCalculator.Component> deductions = List.of();
        PayrollCalculator.Result result = new PayrollCalculator.Result(
                ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, List.of());

        if (configurations.size() == 1) {
            SalaryConfiguration configuration = configurations.get(0);
            earnings = components(configuration, SalaryComponentType.EARNING);
            deductions = components(configuration, SalaryComponentType.DEDUCTION);
            result = PayrollCalculator.calculate(new PayrollCalculator.Input(
                    configuration.getBasicSalary(),
                    configuration.getAttendanceUnitsPerMonth(),
                    payable,
                    unpaid,
                    earnings,
                    deductions));
            warnings.addAll(result.warnings());
        }

        return new EmployeeCalculation(
                employee,
                configurations.size() == 1 ? configurations.get(0) : null,
                payable,
                unpaid,
                result,
                earnings,
                deductions,
                statusNames(statusCounts),
                List.copyOf(warnings),
                List.copyOf(errors));
    }

    private List<Employee> eligibleEmployees(Long organizationId, LocalDate monthEnd) {
        List<Employee> employees = employeeRepository.findAllByOrganizationId(organizationId)
                .stream()
                .filter(employee -> employee.getEmploymentStatus() == EmploymentStatus.ACTIVE)
                .filter(employee -> !employee.getJoiningDate().isAfter(monthEnd))
                .filter(employee -> employee.getDeactivatedAt() == null
                        || employee.getDeactivatedAt().toLocalDate().isAfter(monthEnd))
                .sorted((left, right) -> left.getEmployeeCode()
                        .compareToIgnoreCase(right.getEmployeeCode()))
                .toList();

        if (employees.size() > PayrollValidator.MAX_EMPLOYEES_PER_PERIOD) {
            throw new InvalidPayrollRequestException(
                    "Payroll periods support at most "
                            + PayrollValidator.MAX_EMPLOYEES_PER_PERIOD + " employees.");
        }
        return employees;
    }

    private static Map<String, Long> statusNames(Map<AttendanceStatus, Long> counts) {
        Map<String, Long> result = new HashMap<>();
        counts.forEach((status, count) -> result.put(status.name(), count));
        return Map.copyOf(result);
    }

    private static boolean covers(List<LeaveRequest> leaves, LocalDate date) {
        return leaves.stream().anyMatch(leave -> !leave.getStartDate().isAfter(date)
                && !leave.getEndDate().isBefore(date));
    }

    private static List<PayrollCalculator.Component> components(
            SalaryConfiguration configuration, SalaryComponentType type) {

        return configuration.getComponents().stream()
                .filter(component -> component.getType() == type)
                .map(component -> new PayrollCalculator.Component(
                        component.getName(), component.getAmount()))
                .toList();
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
            BigDecimal payableUnits,
            BigDecimal unpaidAbsenceUnits,
            PayrollCalculator.Result result,
            List<PayrollCalculator.Component> earnings,
            List<PayrollCalculator.Component> deductions,
            Map<String, Long> statusCounts,
            List<String> warnings,
            List<String> errors) {
    }
}
