package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.dto.PunchResponse;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.assignment;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.schedule;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AttendanceScheduleCalculationTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private AttendanceScheduleRepository scheduleRepository;

    @Autowired
    private EmployeeScheduleAssignmentRepository assignmentRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private AttendanceRecordingService recordingService;

    @Autowired
    private AttendanceDomainSupport support;

    private Organization organization;
    private Employee employee;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "schedule");
        employee = employee(employeeRepository, organization, "SCHED-1");
        settings(settingsRepository, organization);
    }

    @Test
    void overnightShiftSpansMidnightAndEarlyPunchesBelongToPreviousWorkDate() {
        AttendanceSchedule night = schedule(
                scheduleRepository, organization, "night-shift",
                LocalTime.of(22, 0), LocalTime.of(6, 0), true);
        assignment(assignmentRepository, organization, employee, night,
                LocalDate.of(2024, 1, 1), null);

        PunchResponse checkIn = punch(employee, "night-in", Instant.parse("2026-06-15T22:00:00Z"));
        PunchResponse checkOut = punch(employee, "night-out", Instant.parse("2026-06-16T06:30:00Z"),
                AttendanceEventType.CHECK_OUT);

        assertThat(checkIn.workDate()).isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(checkOut.workDate()).isEqualTo(LocalDate.of(2026, 6, 15));

        DailyAttendance daily = dailyAttendanceRepository.findById(
                checkOut.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getScheduledStart()).isEqualTo(Instant.parse("2026-06-15T22:00:00Z"));
        assertThat(daily.getScheduledEnd()).isEqualTo(Instant.parse("2026-06-16T06:00:00Z"));
        assertThat(daily.getWorkedMinutes()).isEqualTo(480);
        assertThat(daily.getLateMinutes()).isZero();
    }

    @Test
    void earlyMorningOvernightCheckInIsAttributedToThePreviousWorkDate() {
        AttendanceSchedule night = schedule(
                scheduleRepository, organization, "night-early",
                LocalTime.of(22, 0), LocalTime.of(6, 0), true);
        assignment(assignmentRepository, organization, employee, night,
                LocalDate.of(2024, 1, 1), null);

        PunchResponse early = punch(employee, "night-early-in", Instant.parse("2026-06-16T01:15:00Z"));

        assertThat(early.workDate()).isEqualTo(LocalDate.of(2026, 6, 15));
    }

    @Test
    void assignmentsOutsideTheirEffectiveRangeDoNotOverrideDefaults() {
        AttendanceSchedule night = schedule(
                scheduleRepository, organization, "night-expired",
                LocalTime.of(22, 0), LocalTime.of(6, 0), true);
        assignment(assignmentRepository, organization, employee, night,
                LocalDate.of(2024, 1, 1), LocalDate.of(2026, 6, 14));

        PunchResponse response = punch(employee, "default-in", Instant.parse("2026-06-15T09:00:00Z"));

        DailyAttendance daily = dailyAttendanceRepository.findById(
                response.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getScheduledStart()).isEqualTo(Instant.parse("2026-06-15T09:00:00Z"));
        assertThat(daily.getScheduledEnd()).isEqualTo(Instant.parse("2026-06-15T17:00:00Z"));
    }

    @Test
    void springForwardGapIsShiftedForwardInOrganizationTimezone() {
        ZoneId newYork = ZoneId.of("America/New_York");
        AttendanceDomainSupport.ScheduleWindow window = window(LocalTime.of(2, 30), LocalTime.of(10, 30));

        assertThat(support.scheduledStart(LocalDate.of(2026, 3, 8), window, newYork))
                .isEqualTo(Instant.parse("2026-03-08T07:30:00Z"));
        assertThat(support.scheduledStart(LocalDate.of(2026, 3, 9), window, newYork))
                .isEqualTo(Instant.parse("2026-03-09T06:30:00Z"));
        assertThat(support.scheduledStart(LocalDate.of(2026, 3, 8),
                window(LocalTime.of(9, 0), LocalTime.of(17, 0)), newYork))
                .isEqualTo(Instant.parse("2026-03-08T13:00:00Z"));
    }

    @Test
    void fallBackAmbiguousHourUsesTheEarlierOffset() {
        ZoneId newYork = ZoneId.of("America/New_York");
        AttendanceDomainSupport.ScheduleWindow window = window(LocalTime.of(1, 30), LocalTime.of(9, 30));

        assertThat(support.scheduledStart(LocalDate.of(2026, 11, 1), window, newYork))
                .isEqualTo(Instant.parse("2026-11-01T05:30:00Z"));
        assertThat(support.scheduledStart(LocalDate.of(2026, 11, 2), window, newYork))
                .isEqualTo(Instant.parse("2026-11-02T06:30:00Z"));
    }

    @Test
    void lateMinutesAreCalculatedAgainstLocalScheduleAcrossDst() {
        AttendanceSettings nySettings = settingsRepository.findByOrganizationId(
                organization.getId()).orElseThrow();
        nySettings.update("America/New_York", 0, CalculationPolicy.STANDARD,
                LocalTime.of(9, 0), LocalTime.of(17, 0), 60, "MON,TUE,WED,THU,FRI,SUN", null);
        settingsRepository.saveAndFlush(nySettings);

        PunchResponse checkIn = punch(employee, "dst-in", Instant.parse("2026-03-08T13:10:00Z"));
        punch(employee, "dst-out", Instant.parse("2026-03-08T21:00:00Z"),
                AttendanceEventType.CHECK_OUT);

        assertThat(checkIn.workDate()).isEqualTo(LocalDate.of(2026, 3, 8));
        DailyAttendance daily = dailyAttendanceRepository.findById(
                checkIn.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getScheduledStart()).isEqualTo(Instant.parse("2026-03-08T13:00:00Z"));
        assertThat(daily.getLateMinutes()).isEqualTo(10);
        assertThat(daily.getFirstCheckIn()).isEqualTo(Instant.parse("2026-03-08T13:10:00Z"));
    }

    @Test
    void punchIsConvertedToTheOrganizationTimezoneWorkDate() {
        AttendanceSettings kolkata = settingsRepository.findByOrganizationId(
                organization.getId()).orElseThrow();
        kolkata.update("Asia/Kolkata", 0, CalculationPolicy.STANDARD,
                LocalTime.of(9, 0), LocalTime.of(17, 0), 30, "MON,TUE,WED,THU,FRI,SUN", null);
        settingsRepository.saveAndFlush(kolkata);

        PunchResponse checkIn = punch(employee, "ist-in", Instant.parse("2026-06-15T03:30:00Z"));
        punch(employee, "ist-out", Instant.parse("2026-06-15T11:30:00Z"),
                AttendanceEventType.CHECK_OUT);

        assertThat(checkIn.workDate()).isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(checkIn.timeZoneId()).isEqualTo("Asia/Kolkata");
        DailyAttendance daily = dailyAttendanceRepository.findById(
                checkIn.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getScheduledStart()).isEqualTo(Instant.parse("2026-06-15T03:30:00Z"));
        assertThat(daily.getScheduledEnd()).isEqualTo(Instant.parse("2026-06-15T11:30:00Z"));
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
    }

    @Test
    void workingDaysAreParsedAndNormalizedDeterministically() {
        assertThat(support.parseWorkingDays(" fri,mon "))
                .containsExactlyInAnyOrder(DayOfWeek.FRIDAY, DayOfWeek.MONDAY);
        assertThat(support.normalizeWorkingDays("sun,mon,wed"))
                .isEqualTo("MON,WED,SUN");
        assertThat(support.isWorkingDay(LocalDate.of(2026, 6, 20), "MON,TUE,WED,THU,FRI"))
                .isFalse();
        assertThatThrownBy(() -> support.parseWorkingDays("MON,FOO"))
                .isInstanceOf(InvalidAttendanceRequestException.class);
        assertThatThrownBy(() -> support.requireZone("Mars/Olympus"))
                .isInstanceOf(InvalidAttendanceRequestException.class);
    }

    private PunchResponse punch(Employee target, String key, Instant occurredAt) {
        return punch(target, key, occurredAt, AttendanceEventType.CHECK_IN);
    }

    private PunchResponse punch(
            Employee target, String key, Instant occurredAt, AttendanceEventType type) {

        PunchRequest request = new PunchRequest(target.getId(), key, occurredAt);
        return type == AttendanceEventType.CHECK_IN
                ? recordingService.checkIn(organization.getId(), "admin@example.com", request)
                : recordingService.checkOut(organization.getId(), "admin@example.com", request);
    }

    private static AttendanceDomainSupport.ScheduleWindow window(LocalTime start, LocalTime end) {
        return new AttendanceDomainSupport.ScheduleWindow(
                "test", start, end, 0, EnumSet.allOf(DayOfWeek.class), false, false);
    }
}
