package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.dto.PunchResponse;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException;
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

import java.time.Instant;
import java.time.LocalDate;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AttendanceRecordingIntegrationTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private AttendanceEventRepository eventRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private HolidayRepository holidayRepository;

    @Autowired
    private LeaveTypeRepository leaveTypeRepository;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private AttendanceAuditRecordRepository auditRecordRepository;

    @Autowired
    private AttendanceRecordingService recordingService;

    private Organization organization;
    private Employee employee;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "recording");
        employee = employee(employeeRepository, organization, "REC-1");
        settings(settingsRepository, organization);
    }

    @Test
    void onTimeFullDayProducesPresentWithBreakDeductedOnce() {
        PunchResponse checkIn = punch(AttendanceEventType.CHECK_IN, "in-1", at("09:00:00"));
        PunchResponse checkOut = punch(AttendanceEventType.CHECK_OUT, "out-1", at("17:00:00"));

        assertThat(checkIn.duplicateRequest()).isFalse();
        assertThat(checkOut.duplicateRequest()).isFalse();
        assertThat(checkIn.workDate()).isEqualTo(WORK_DATE);
        assertThat(checkOut.dailyAttendanceId()).isEqualTo(checkIn.dailyAttendanceId());

        DailyAttendance daily = dailyAttendanceRepository.findById(
                checkIn.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(daily.getWorkedMinutes()).isEqualTo(420);
        assertThat(daily.getLateMinutes()).isZero();
        assertThat(daily.getBreakMinutes()).isEqualTo(60);
        assertThat(daily.getFirstCheckIn()).isEqualTo(at("09:00:00"));
        assertThat(daily.getLastCheckOut()).isEqualTo(at("17:00:00"));
        assertThat(eventRepository.findByOrganizationIdAndEmployeeIdAndWorkDateOrderByOccurredAtAsc(
                organization.getId(), employee.getId(), WORK_DATE)).hasSize(2);
    }

    @Test
    void lateArrivalIsReportedInMinutesPastGracePeriod() {
        punch(AttendanceEventType.CHECK_IN, "in-late", at("09:12:30"));
        punch(AttendanceEventType.CHECK_OUT, "out-late", at("17:00:00"));

        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.LATE);
        assertThat(daily.getLateMinutes()).isEqualTo(13);
    }

    @Test
    void multiplePairsAccumulateWorkedMinutes() {
        punch(AttendanceEventType.CHECK_IN, "in-1", at("09:00:00"));
        punch(AttendanceEventType.CHECK_OUT, "out-1", at("12:00:00"));
        punch(AttendanceEventType.CHECK_IN, "in-2", at("13:00:00"));
        PunchResponse last = punch(AttendanceEventType.CHECK_OUT, "out-2", at("17:00:00"));

        DailyAttendance daily = dailyAttendanceRepository.findById(
                last.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getWorkedMinutes()).isEqualTo(300);
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
    }

    @Test
    void openCheckInRemainsIncompleteAndNoTimeIsInvented() {
        PunchResponse response = punch(AttendanceEventType.CHECK_IN, "in-open", at("09:00:00"));

        DailyAttendance daily = dailyAttendanceRepository.findById(
                response.dailyAttendanceId()).orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.INCOMPLETE);
        assertThat(daily.getLastCheckOut()).isNull();
        assertThat(daily.getWorkedMinutes()).isZero();
    }

    @Test
    void consecutiveCheckInsAreRejected() {
        punch(AttendanceEventType.CHECK_IN, "in-1", at("09:00:00"));

        assertThatThrownBy(() -> punch(AttendanceEventType.CHECK_IN, "in-2", at("10:00:00")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("open check-in");
        assertThat(eventRepository.findByOrganizationIdAndEmployeeIdAndWorkDateOrderByOccurredAtAsc(
                organization.getId(), employee.getId(), WORK_DATE)).hasSize(1);
    }

    @Test
    void checkOutRequiresAnOpenCheckInAndCannotPrecedeIt() {
        assertThatThrownBy(() -> punch(AttendanceEventType.CHECK_OUT, "out-1", at("09:00:00")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("no open check-in");

        punch(AttendanceEventType.CHECK_IN, "in-1", at("09:00:00"));
        assertThatThrownBy(() -> punch(AttendanceEventType.CHECK_OUT, "out-early", at("08:59:00")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("must not occur before");
    }

    @Test
    void replayedIdempotencyKeyReturnsOriginalEventWithoutSideEffects() {
        PunchResponse first = punch(AttendanceEventType.CHECK_IN, "key-repeat", at("09:00:00"));

        PunchResponse replay = punch(AttendanceEventType.CHECK_IN, "key-repeat", at("11:00:00"));

        assertThat(replay.duplicateRequest()).isTrue();
        assertThat(replay.eventId()).isEqualTo(first.eventId());
        assertThat(replay.occurredAt()).isEqualTo(first.occurredAt());
        assertThat(replay.dailyAttendanceId()).isEqualTo(first.dailyAttendanceId());
        assertThat(eventRepository.findByOrganizationIdAndEmployeeIdAndWorkDateOrderByOccurredAtAsc(
                organization.getId(), employee.getId(), WORK_DATE)).hasSize(1);
        assertThat(auditRecordRepository.findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                organization.getId(), "ATTENDANCE_EVENT", first.eventId())).hasSize(1);
    }

    @Test
    void idempotencyKeyCannotBeReusedForADifferentAction() {
        punch(AttendanceEventType.CHECK_IN, "key-cross-action", at("09:00:00"));

        assertThatThrownBy(() -> punch(
                AttendanceEventType.CHECK_OUT, "key-cross-action", at("10:00:00")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("different attendance action");
    }

    @Test
    void idempotencyKeysAreScopedToTheOrganization() {
        Organization other = organization(organizationRepository, "recording-other");
        Employee otherEmployee = employee(employeeRepository, other, "REC-OTHER");
        settings(settingsRepository, other);

        PunchResponse first = punch(AttendanceEventType.CHECK_IN, "shared-key", at("09:00:00"));
        PunchResponse otherOrg = recordingService.checkIn(
                other.getId(), "other@example.com",
                new PunchRequest(otherEmployee.getId(), "shared-key", at("09:00:00")));

        assertThat(otherOrg.duplicateRequest()).isFalse();
        assertThat(otherOrg.eventId()).isNotEqualTo(first.eventId());
        assertThat(eventRepository.findByOrganizationIdAndIdempotencyKey(
                other.getId(), "shared-key")).isPresent();
    }

    @Test
    void inactiveEmployeeCannotPunch() {
        employee.deactivate();
        employeeRepository.saveAndFlush(employee);

        assertThatThrownBy(() -> punch(AttendanceEventType.CHECK_IN, "in-inactive", at("09:00:00")))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("inactive employee");
    }

    @Test
    void employeeFromAnotherOrganizationIsNotFound() {
        Organization other = organization(organizationRepository, "recording-foreign");
        Employee foreign = employee(employeeRepository, other, "REC-FOREIGN");

        assertThatThrownBy(() -> recordingService.checkIn(
                organization.getId(), "admin@example.com",
                new PunchRequest(foreign.getId(), "in-foreign", at("09:00:00"))))
                .isInstanceOf(AttendanceNotFoundException.class);
    }

    @Test
    void missingSettingsAreRejected() {
        Organization unconfigured = organization(organizationRepository, "recording-unconfigured");
        Employee unconfiguredEmployee = employee(employeeRepository, unconfigured, "REC-UNCONFIG");

        assertThatThrownBy(() -> recordingService.checkIn(
                unconfigured.getId(), "admin@example.com",
                new PunchRequest(unconfiguredEmployee.getId(), "in-unconfigured", at("09:00:00"))))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("settings are not configured");
    }

    @Test
    void holidayOverridesCalculatedStatus() {
        AttendanceTestFixtures.holiday(holidayRepository, organization, WORK_DATE);

        punch(AttendanceEventType.CHECK_IN, "in-holiday", at("09:00:00"));
        punch(AttendanceEventType.CHECK_OUT, "out-holiday", at("17:00:00"));

        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.HOLIDAY);
        assertThat(daily.getWorkedMinutes()).isEqualTo(420);
    }

    @Test
    void approvedLeaveOverridesCalculatedStatusButPendingLeaveDoesNot() {
        LeaveType leaveType = AttendanceTestFixtures.leaveType(
                leaveTypeRepository, organization, "Casual");
        AttendanceTestFixtures.leaveRequest(
                leaveRequestRepository, organization, employee, leaveType,
                WORK_DATE, WORK_DATE, LeaveStatus.APPROVED);

        punch(AttendanceEventType.CHECK_IN, "in-leave", at("09:00:00"));
        punch(AttendanceEventType.CHECK_OUT, "out-leave", at("17:00:00"));

        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.ON_LEAVE);
    }

    @Test
    void nonWorkingDayIsRecordedAsWeekOff() {
        LocalDate saturday = LocalDate.of(2026, 6, 20);
        recordingService.checkIn(organization.getId(), "admin@example.com", new PunchRequest(
                employee.getId(), "in-saturday",
                saturday.atTime(9, 0).atZone(java.time.ZoneOffset.UTC).toInstant()));
        recordingService.checkOut(organization.getId(), "admin@example.com", new PunchRequest(
                employee.getId(), "out-saturday",
                saturday.atTime(17, 0).atZone(java.time.ZoneOffset.UTC).toInstant()));

        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), saturday)
                .orElseThrow();
        assertThat(daily.getStatus()).isEqualTo(AttendanceStatus.WEEK_OFF);
    }

    @Test
    void eventsQueryIsOrganizationScopedValidatedAndOrdered() {
        Organization other = organization(organizationRepository, "recording-events-other");
        Employee foreign = employee(employeeRepository, other, "REC-EVENTS-FOREIGN");
        settings(settingsRepository, other);
        recordingService.checkIn(other.getId(), "other@example.com", new PunchRequest(
                foreign.getId(), "other-event", at("09:00:00")));

        punch(AttendanceEventType.CHECK_IN, "in-query", at("09:00:00"));

        PageResponse<?> own = recordingService.events(
                organization.getId(), employee.getId(), WORK_DATE, WORK_DATE, 0, 20);
        assertThat(own.totalElements()).isEqualTo(1);
        assertThat(own.content()).hasSize(1);

        PageResponse<?> foreignFiltered = recordingService.events(
                organization.getId(), foreign.getId(), null, null, 0, 20);
        assertThat(foreignFiltered.totalElements()).isZero();

        assertThatThrownBy(() -> recordingService.events(
                organization.getId(), null, WORK_DATE, WORK_DATE.minusDays(1), 0, 20))
                .isInstanceOf(InvalidAttendanceRequestException.class);
        assertThatThrownBy(() -> recordingService.events(
                organization.getId(), null, null, null, 0, 101))
                .isInstanceOf(InvalidAttendanceRequestException.class);
    }

    private PunchResponse punch(AttendanceEventType type, String key, Instant occurredAt) {
        PunchRequest request = new PunchRequest(employee.getId(), key, occurredAt);
        return type == AttendanceEventType.CHECK_IN
                ? recordingService.checkIn(organization.getId(), "admin@example.com", request)
                : recordingService.checkOut(organization.getId(), "admin@example.com", request);
    }

    private static Instant at(String time) {
        return Instant.parse("2026-06-15T" + time + "Z");
    }
}
