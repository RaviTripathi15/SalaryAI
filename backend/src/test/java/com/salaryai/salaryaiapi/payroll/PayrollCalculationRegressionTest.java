package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.attendance.Holiday;
import com.salaryai.salaryaiapi.attendance.HolidayRepository;
import com.salaryai.salaryaiapi.attendance.LeaveRequest;
import com.salaryai.salaryaiapi.attendance.LeaveRequestRepository;
import com.salaryai.salaryaiapi.attendance.LeaveStatus;
import com.salaryai.salaryaiapi.attendance.LeaveType;
import com.salaryai.salaryaiapi.attendance.LeaveTypeRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationUpdateRequest;
import com.salaryai.salaryaiapi.payroll.exception.PayrollConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** End-to-end regressions for the audited payroll calculation and lock paths. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PayrollCalculationRegressionTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository attendanceSettingsRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private LeaveTypeRepository leaveTypeRepository;

    @Autowired
    private HolidayRepository holidayRepository;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private SalaryConfigurationRepository salaryConfigurationRepository;

    @Autowired
    private PayrollRecordRepository recordRepository;

    @Autowired
    private PayrollPeriodRepository periodRepository;

    @Autowired
    private PayrollCalculationService calculationService;

    @Autowired
    private PayrollPeriodService periodService;

    @Autowired
    private SalaryConfigurationService salaryConfigurationService;

    @Test
    void employmentWindowAndEffectiveDatedConfigurationsProduceAuditedSegments() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "window"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-WINDOW-1",
                LocalDate.of(2026, 6, 15), EmploymentStatus.INACTIVE,
                LocalDateTime.of(2026, 6, 20, 0, 0));
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);

        SalaryConfiguration first = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("22000.00"), 22,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 16));
        first.replaceComponents(List.of(new SalaryComponent(
                organization, SalaryComponentType.EARNING,
                "Allowance", new BigDecimal("1000.00"))));
        salaryConfigurationRepository.saveAndFlush(first);

        SalaryConfiguration second = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("11000.00"), 22,
                LocalDate.of(2026, 6, 17), null);
        second.replaceComponents(List.of(new SalaryComponent(
                organization, SalaryComponentType.DEDUCTION,
                "Organization-defined deduction", new BigDecimal("500.00"))));
        salaryConfigurationRepository.saveAndFlush(second);

        for (LocalDate date = LocalDate.of(2026, 6, 15);
             !date.isAfter(LocalDate.of(2026, 6, 19)); date = date.plusDays(1)) {
            PayrollTestFixtures.daily(
                    dailyAttendanceRepository, organization, employee, date,
                    AttendanceStatus.PRESENT);
        }

        PayrollCalculationService.PeriodCalculation calculation =
                calculationService.calculate(
                        organization.getId(), PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH);
        assertThat(calculation.employees()).hasSize(1);
        PayrollCalculationService.EmployeeCalculation item = calculation.employees().get(0);
        assertThat(item.employmentWindow().fromInclusive()).isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(item.employmentWindow().toExclusive()).isEqualTo(LocalDate.of(2026, 6, 20));
        assertThat(item.segments()).hasSize(2);
        assertMoney(item.payableUnits(), "5.00");
        assertMoney(item.result().basicSalary(), "3500.00");
        assertMoney(item.result().totalEarnings(), "90.91");
        assertMoney(item.result().totalDeductions(), "68.18");
        assertMoney(item.result().netPayable(), "3522.73");
        assertThat(item.errors()).isEmpty();

        periodService.finalizePeriod(
                organization.getId(), organization.getEmail(),
                new PayrollPeriodRequest(PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH));

        PayrollRecord record = recordRepository
                .findAllByOrganizationIdAndPeriodId(
                        organization.getId(),
                        periodService.history(organization.getId(), 0, 10).content()
                                .get(0).id())
                .get(0);
        assertThat(record.getEmployeeCode()).isEqualTo("PAY-WINDOW-1");
        assertThat(record.getEmployeeName()).isEqualTo("Payroll Tester");
        assertMoney(record.getPayableUnits(), "5.00");
        assertMoney(record.getNetAmount(), "3522.73");
        assertThat(record.getSegments()).hasSize(2);

        PayrollRecordSegment firstSegment = record.getSegments().get(0);
        assertThat(firstSegment.getSequence()).isEqualTo(1);
        assertThat(firstSegment.getFrom()).isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(firstSegment.getTo()).isEqualTo(LocalDate.of(2026, 6, 17));
        assertMoney(firstSegment.getChargeableUnits(), "2.00");
        assertMoney(firstSegment.getNetAmount(), "2090.91");

        PayrollRecordSegment secondSegment = record.getSegments().get(1);
        assertThat(secondSegment.getSequence()).isEqualTo(2);
        assertThat(secondSegment.getFrom()).isEqualTo(LocalDate.of(2026, 6, 17));
        assertThat(secondSegment.getTo()).isEqualTo(LocalDate.of(2026, 6, 20));
        assertMoney(secondSegment.getChargeableUnits(), "3.00");
        assertMoney(secondSegment.getNetAmount(), "1431.82");
    }

    @Test
    void paidAndUnpaidLeaveAreClassifiedAndAttendanceErrorsBlockFinalization() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "leave"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-LEAVE-1");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("22000.00"), 22);

        LeaveType paidType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Paid leave", true, true));
        LeaveType unpaidType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Unpaid leave", false, true));
        approveLeave(organization, employee, paidType, LocalDate.of(2026, 6, 4));
        approveLeave(organization, employee, unpaidType, LocalDate.of(2026, 6, 5));

        for (LocalDate date = PayrollTestFixtures.MONTH_START;
             !date.isAfter(PayrollTestFixtures.MONTH_END); date = date.plusDays(1)) {
            if (date.getDayOfWeek().getValue() > 5 || date.getDayOfMonth() == 4
                    || date.getDayOfMonth() == 5 || date.getDayOfMonth() == 8) {
                continue;
            }
            AttendanceStatus status = date.getDayOfMonth() == 9
                    ? AttendanceStatus.INCOMPLETE : AttendanceStatus.PRESENT;
            PayrollTestFixtures.daily(
                    dailyAttendanceRepository, organization, employee, date, status);
        }
        PayrollTestFixtures.daily(
                dailyAttendanceRepository, organization, employee,
                LocalDate.of(2026, 6, 4), AttendanceStatus.ON_LEAVE);
        PayrollTestFixtures.daily(
                dailyAttendanceRepository, organization, employee,
                LocalDate.of(2026, 6, 5), AttendanceStatus.ON_LEAVE);

        PayrollCalculationService.PeriodCalculation calculation =
                calculationService.calculate(
                        organization.getId(), PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH);
        PayrollCalculationService.EmployeeCalculation item = calculation.employees().get(0);
        assertMoney(item.payableUnits(), "19.00");
        assertMoney(item.unpaidAbsenceUnits(), "3.00");
        assertMoney(item.paidLeaveUnits(), "1.00");
        assertMoney(item.unpaidLeaveUnits(), "1.00");
        assertThat(item.warnings()).contains("UNPAID_LEAVE_DEDUCTED");
        assertThat(item.errors()).contains(
                "MISSING_DAILY_ATTENDANCE_RECORDS",
                "INCOMPLETE_ATTENDANCE_RECORDS");

        var preview = periodService.preview(
                organization.getId(),
                new PayrollPeriodRequest(PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH));
        assertThat(preview.employees()).hasSize(1);
        assertThat(preview.employees().get(0).status()).isEqualTo("BLOCKED");
        assertThat(preview.employees().get(0).errors()).contains(
                "MISSING_DAILY_ATTENDANCE_RECORDS",
                "INCOMPLETE_ATTENDANCE_RECORDS");

        assertThatThrownBy(() -> periodService.finalizePeriod(
                organization.getId(), organization.getEmail(),
                new PayrollPeriodRequest(PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)))
                .isInstanceOf(PayrollConflictException.class)
                .hasMessageContaining("blocking validation errors");
    }

    @Test
    void nonWorkingDayLeaveAndHolidayDoNotOverpayPayroll() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "weekend"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-WEEKEND-1");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("22000.00"), 22);
        PayrollTestFixtures.workingDayAttendance(
                dailyAttendanceRepository, organization, employee);

        LeaveType paidType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Paid leave", true, true));
        approveLeave(organization, employee, paidType, LocalDate.of(2026, 6, 6));
        holidayRepository.saveAndFlush(new Holiday(
                organization, "Weekend holiday", LocalDate.of(2026, 6, 7),
                "No payroll effect outside the working-day schedule", "default"));

        PayrollCalculationService.EmployeeCalculation item =
                calculationService.calculate(
                        organization.getId(), PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)
                        .employees().get(0);

        assertMoney(item.payableUnits(), "22.00");
        assertMoney(item.segments().get(0).chargeableUnits(), "22.00");
        assertMoney(item.result().netPayable(), "22000.00");
        assertThat(item.warnings()).doesNotContain("PAYABLE_UNITS_EXCEED_DIVISOR");
        assertThat(item.errors()).isEmpty();
    }

    @Test
    void chargeableUnitsAboveDivisorBlockFinalization() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "overcharge"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-OVERCHARGE-1");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("22000.00"), 22);
        PayrollTestFixtures.workingDayAttendance(
                dailyAttendanceRepository, organization, employee);
        PayrollTestFixtures.daily(
                dailyAttendanceRepository, organization, employee,
                LocalDate.of(2026, 6, 6), AttendanceStatus.PRESENT);

        PayrollCalculationService.EmployeeCalculation item =
                calculationService.calculate(
                        organization.getId(), PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)
                        .employees().get(0);
        assertMoney(item.segments().get(0).chargeableUnits(), "23.00");
        assertThat(item.errors()).contains("CHARGEABLE_UNITS_EXCEED_DIVISOR");

        assertThatThrownBy(() -> periodService.finalizePeriod(
                organization.getId(), organization.getEmail(),
                new PayrollPeriodRequest(PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)))
                .isInstanceOf(PayrollConflictException.class)
                .hasMessageContaining("blocking validation errors");
    }

    @Test
    void legacyFinalizedRecordDirectlyReferencingConfigurationBlocksChanges() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "legacy"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-LEGACY-1");
        SalaryConfiguration configuration = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("10000.00"), 22);
        PayrollPeriod period = periodRepository.saveAndFlush(
                new PayrollPeriod(organization, PayrollTestFixtures.YEAR,
                        PayrollTestFixtures.MONTH, organization.getEmail()));
        period.markFinalized(organization.getEmail(), Instant.now());
        periodRepository.saveAndFlush(period);

        recordRepository.saveAndFlush(new PayrollRecord(
                organization, period, employee, employee.getEmployeeCode(),
                employee.getFirstName() + " " + employee.getLastName(),
                PayrollStatus.FINALIZED, "USD", "1.0", configuration.getId(),
                configuration.getEffectiveFrom(), configuration.getEffectiveTo(),
                PayrollTestFixtures.MONTH_END,
                new BigDecimal("10000.00"), 22,
                new BigDecimal("22.00"), BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2), new BigDecimal("10000.00"),
                BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                new BigDecimal("10000.00"), ""));

        assertThatThrownBy(() -> salaryConfigurationService.update(
                organization.getId(), configuration.getId(),
                new SalaryConfigurationUpdateRequest(
                        configuration.getVersion(), "USD", PaymentFrequency.MONTHLY,
                        new BigDecimal("12000.00"), 22,
                        configuration.getEffectiveFrom(), configuration.getEffectiveTo(),
                        List.of())))
                .isInstanceOf(PayrollConflictException.class)
                .hasMessageContaining("Finalized payroll periods cannot be changed.");
    }

    @Test
    void finalizedSalaryConfigurationCannotBeChanged() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "guard"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-GUARD-1");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        SalaryConfiguration configuration = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("10000.00"), 22);
        PayrollTestFixtures.workingDayAttendance(
                dailyAttendanceRepository, organization, employee);

        periodService.finalizePeriod(
                organization.getId(), organization.getEmail(),
                new PayrollPeriodRequest(PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH));

        assertThatThrownBy(() -> salaryConfigurationService.update(
                organization.getId(), configuration.getId(),
                new SalaryConfigurationUpdateRequest(
                        configuration.getVersion(), "USD", PaymentFrequency.MONTHLY,
                        new BigDecimal("30000.00"), 22,
                        configuration.getEffectiveFrom(), configuration.getEffectiveTo(),
                        List.of())))
                .isInstanceOf(PayrollConflictException.class)
                .hasMessageContaining("Finalized payroll periods cannot be changed.");
    }

    @Test
    void overPrecisionMoneyIsRejectedBeforePersistence() {
        Organization organization = organizationRepository.saveAndFlush(
                PayrollTestFixtures.organization(organizationRepository, "precision"));
        Employee employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-PRECISION-1");

        assertThatThrownBy(() -> salaryConfigurationService.create(
                organization.getId(),
                new SalaryConfigurationRequest(
                        employee.getId(), "USD", PaymentFrequency.MONTHLY,
                        PayrollCalculator.MAX_DATABASE_MONEY.add(new BigDecimal("0.01")), 22,
                        LocalDate.of(2026, 6, 1), null, List.of())))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Basic salary exceeds supported precision.");
    }

    private void approveLeave(
            Organization organization, Employee employee, LeaveType leaveType, LocalDate date) {

        LeaveRequest leave = new LeaveRequest(
                organization, employee, leaveType, date, date, "Approved absence");
        leave.decide(LeaveStatus.APPROVED, "admin@example.com");
        leaveRequestRepository.saveAndFlush(leave);
    }

    private static void assertMoney(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }
}
