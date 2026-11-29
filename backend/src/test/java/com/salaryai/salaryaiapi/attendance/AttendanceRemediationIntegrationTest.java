package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.CorrectionRequest;
import com.salaryai.salaryaiapi.attendance.dto.HolidayRequest;
import com.salaryai.salaryaiapi.attendance.dto.LeaveRequestCreate;
import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.dto.ScheduleAssignmentRequest;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import jakarta.persistence.Table;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.leaveType;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.schedule;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phase 4.1 regression coverage for calculation, locking and correction integrity. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AttendanceRemediationIntegrationTest {

    @Autowired private OrganizationRepository organizationRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private AttendanceSettingsRepository settingsRepository;
    @Autowired private AttendanceScheduleRepository scheduleRepository;
    @Autowired private EmployeeScheduleAssignmentRepository assignmentRepository;
    @Autowired private LeaveTypeRepository leaveTypeRepository;
    @Autowired private HolidayRepository holidayRepository;
    @Autowired private AttendanceEventRepository eventRepository;
    @Autowired private DailyAttendanceRepository dailyAttendanceRepository;
    @Autowired private AttendanceRecordingService recordingService;
    @Autowired private AttendanceCorrectionService correctionService;
    @Autowired private AttendanceConfigurationService configurationService;
    @Autowired private AttendanceQueryService queryService;
    @Autowired private LeaveService leaveService;
    @Autowired private HolidayService holidayService;

    private Organization organization;
    private Employee employee;
    private AttendanceSettings attendanceSettings;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "remediation");
        employee = employee(employeeRepository, organization, "REM-1");
        attendanceSettings = settings(settingsRepository, organization);
    }

    @Test
    void payrollLockBlocksNewPunchesAndReplaysUseStoredWorkDate() {
        punch("in-lock", at(WORK_DATE, "09:00:00"), employee.getId());
        punchOut("out-lock", at(WORK_DATE, "17:00:00"), employee.getId());
        attendanceSettings.update(
                "UTC", 0, CalculationPolicy.STRICT, LocalTime.of(9, 0), LocalTime.of(17, 0),
                60, "MON,TUE,WED,THU,FRI", WORK_DATE);
        settingsRepository.saveAndFlush(attendanceSettings);

        assertThatThrownBy(() -> punch("in-new", at(WORK_DATE, "10:00:00"), employee.getId()))
                .isInstanceOf(AttendanceConflictException.class);
        assertThatThrownBy(() -> punch(
                "in-lock", at(WORK_DATE.plusDays(30), "10:00:00"), employee.getId()))
                .isInstanceOf(AttendanceConflictException.class);
    }

    @Test
    void idempotencyKeyCannotBeReusedForAnotherEmployee() {
        Employee other = employee(employeeRepository, organization, "REM-2");
        punch("shared-key", at(WORK_DATE, "09:00:00"), employee.getId());

        assertThatThrownBy(() -> punch("shared-key", at(WORK_DATE, "09:00:00"), other.getId()))
                .isInstanceOf(AttendanceConflictException.class);
        assertThat(eventRepository.findByOrganizationIdAndIdempotencyKey(
                organization.getId(), "shared-key")).isPresent();
    }

    @Test
    void authorizedCorrectionSurvivesLaterPunchRecalculation() {
        punch("in-c", at(WORK_DATE, "09:00:00"), employee.getId());
        punchOut("out-c", at(WORK_DATE, "17:00:00"), employee.getId());
        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();

        correctionService.correct(organization.getId(), "admin", new CorrectionRequest(
                daily.getId(), "Manager authorized adjustment", AttendanceStatus.PRESENT,
                at(WORK_DATE, "10:00:00"), at(WORK_DATE, "16:00:00"), daily.getVersion()));

        punch("in-c2", at(WORK_DATE, "18:00:00"), employee.getId());
        punchOut("out-c2", at(WORK_DATE, "19:00:00"), employee.getId());

        DailyAttendance after = dailyAttendanceRepository.findById(daily.getId()).orElseThrow();
        assertThat(after.getWorkedMinutes()).isEqualTo(300);
        assertThat(after.getFirstCheckIn()).isEqualTo(at(WORK_DATE, "10:00:00"));
        assertThat(after.getLastCheckOut()).isEqualTo(at(WORK_DATE, "16:00:00"));
    }

    @Test
    void historicalSnapshotPreventsLaterSettingsFromRewritingCalculation() {
        punch("in-s1", at(WORK_DATE, "09:00:00"), employee.getId());
        punchOut("out-s1", at(WORK_DATE, "12:00:00"), employee.getId());
        punch("in-s2", at(WORK_DATE, "13:00:00"), employee.getId());
        punchOut("out-s2", at(WORK_DATE, "17:00:00"), employee.getId());

        attendanceSettings.update(
                "UTC", 120, CalculationPolicy.STANDARD, LocalTime.of(9, 0), LocalTime.of(17, 0),
                30, "MON,TUE,WED,THU,FRI", null);
        settingsRepository.saveAndFlush(attendanceSettings);
        punch("in-s3", at(WORK_DATE, "18:00:00"), employee.getId());
        punchOut("out-s3", at(WORK_DATE, "19:00:00"), employee.getId());

        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();
        assertThat(daily.getCalculationGraceMinutes()).isZero();
        assertThat(daily.getCalculationPolicy()).isEqualTo(CalculationPolicy.STRICT);
        assertThat(daily.getCalculationBreakMinutes()).isEqualTo(60);
        assertThat(daily.getBreakMinutes()).isEqualTo(180);
    }

    @Test
    void overnightCheckOutIsAnchoredToTheOpenCheckInWorkDate() {
        AttendanceSchedule overnight = schedule(
                scheduleRepository, organization, "night", LocalTime.of(22, 0),
                LocalTime.of(6, 0), true);
        assignmentRepository.saveAndFlush(new EmployeeScheduleAssignment(
                organization, employee, overnight, WORK_DATE.minusDays(1), WORK_DATE));

        var first = punch("in-night", at(WORK_DATE, "22:00:00"), employee.getId());
        var second = punchOut("out-night", at(WORK_DATE.plusDays(1), "06:30:00"), employee.getId());

        assertThat(first.workDate()).isEqualTo(WORK_DATE);
        assertThat(second.workDate()).isEqualTo(WORK_DATE);
    }

    @Test
    void extremeInstantsAreRejectedBeforePersistence() {
        assertThatThrownBy(() -> punch("extreme", Instant.MAX, employee.getId()))
                .isInstanceOf(InvalidAttendanceRequestException.class);
        assertThat(eventRepository.findAll()).isEmpty();
    }

    @Test
    void monthlySummaryReportsUnpunchedWorkingDaysAsAbsent() {
        var summary = queryService.monthlySummary(
                organization.getId(), employee.getId(), WORK_DATE.getYear(), WORK_DATE.getMonthValue());
        Long absent = summary.statusCounts().get(AttendanceStatus.ABSENT);
        assertThat(absent).isNotNull().isPositive();
        assertThat(summary.totalDays()).isGreaterThanOrEqualTo(absent);
    }

    @Test
    void payrollLockBlocksLeaveAndHolidayChanges() {
        attendanceSettings.update(
                "UTC", 0, CalculationPolicy.STRICT, LocalTime.of(9, 0), LocalTime.of(17, 0),
                60, "MON,TUE,WED,THU,FRI", WORK_DATE);
        settingsRepository.saveAndFlush(attendanceSettings);
        Long leaveTypeId = leaveType(leaveTypeRepository, organization, "Casual").getId();

        assertThatThrownBy(() -> leaveService.create(organization.getId(), "admin",
                new LeaveRequestCreate(
                        employee.getId(), leaveTypeId, WORK_DATE, WORK_DATE, "Family event")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
        assertThatThrownBy(() -> holidayService.create(organization.getId(), "admin",
                new HolidayRequest("Locked holiday", WORK_DATE, "Description", "default", null)))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
    }

    @Test
    void settingsTableDeclaresOneSettingsRowPerOrganization() {
        Table table = AttendanceSettings.class.getAnnotation(Table.class);
        assertThat(table).isNotNull();
        assertThat(table.uniqueConstraints()).hasSize(1);
        assertThat(table.uniqueConstraints()[0].columnNames()).containsExactly("organization_id");
    }

    @Test
    void inactiveScheduleCannotBeAssigned() {
        AttendanceSchedule inactive = schedule(
                scheduleRepository, organization, "inactive", LocalTime.of(9, 0),
                LocalTime.of(17, 0), false);
        inactive.update("inactive", LocalTime.of(9, 0), LocalTime.of(17, 0), 30,
                "MON,TUE,WED,THU,FRI", LocalDate.of(2024, 1, 1), null, false, false);
        scheduleRepository.saveAndFlush(inactive);

        assertThatThrownBy(() -> configurationService.createAssignment(organization.getId(),
                new ScheduleAssignmentRequest(employee.getId(), inactive.getId(),
                        WORK_DATE, WORK_DATE.plusDays(1), null),
                "admin"))
                .isInstanceOf(AttendanceConflictException.class);
    }

    private com.salaryai.salaryaiapi.attendance.dto.PunchResponse punch(
            String key, Instant occurredAt, Long employeeId) {

        return recordingService.checkIn(organization.getId(), "admin",
                new PunchRequest(employeeId, key, occurredAt));
    }

    private com.salaryai.salaryaiapi.attendance.dto.PunchResponse punchOut(
            String key, Instant occurredAt, Long employeeId) {

        return recordingService.checkOut(organization.getId(), "admin",
                new PunchRequest(employeeId, key, occurredAt));
    }

    private static Instant at(LocalDate date, String time) {
        return date.atTime(LocalTime.parse(time)).atZone(ZoneId.of("UTC")).toInstant();
    }
}
