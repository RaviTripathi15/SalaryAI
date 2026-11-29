package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.CorrectionRequest;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.attendance.exception.StaleAttendanceVersionException;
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
import java.time.LocalTime;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AttendanceCorrectionIntegrationTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private AttendanceCorrectionRepository correctionRepository;

    @Autowired
    private AttendanceAuditRecordRepository auditRecordRepository;

    @Autowired
    private AttendanceRecordingService recordingService;

    @Autowired
    private AttendanceCorrectionService correctionService;

    @Autowired
    private AttendanceQueryService queryService;

    private Organization organization;
    private Employee employee;
    private DailyAttendance daily;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "correction");
        employee = employee(employeeRepository, organization, "CORR-1");
        settings(settingsRepository, organization);

        recordingService.checkIn(organization.getId(), "admin@example.com", new PunchRequest(
                employee.getId(), "corr-in", Instant.parse("2026-06-15T09:10:00Z")));
        recordingService.checkOut(organization.getId(), "admin@example.com", new PunchRequest(
                employee.getId(), "corr-out", Instant.parse("2026-06-15T17:00:00Z")));
        daily = dailyAttendanceRepository.findByOrganizationIdAndEmployeeIdAndWorkDate(
                organization.getId(), employee.getId(), WORK_DATE).orElseThrow();
    }

    @Test
    void correctionRequiresReasonAndValidTimeOrder() {
        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "  ", AttendanceStatus.PRESENT,
                        null, null, daily.getVersion())))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("reason is required");

        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Clock issue", AttendanceStatus.PRESENT,
                        Instant.parse("2026-06-15T18:00:00Z"),
                        Instant.parse("2026-06-15T17:00:00Z"), daily.getVersion())))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("check-out must not be before corrected check-in");

        assertThat(correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                organization.getId(), org.springframework.data.domain.PageRequest.of(0, 10)))
                .isEmpty();
    }

    @Test
    void correctionPreservesOriginalStateAndIsAuditTrailed() {
        long previousVersion = daily.getVersion();

        var response = correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "  Clock drift  ", AttendanceStatus.PRESENT,
                        Instant.parse("2026-06-15T09:00:00Z"), null, previousVersion));

        assertThat(response.reason()).isEqualTo("Clock drift");
        assertThat(response.previousStatus()).isEqualTo(AttendanceStatus.LATE);
        assertThat(response.correctedStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(response.previousCheckIn()).isEqualTo(Instant.parse("2026-06-15T09:10:00Z"));
        assertThat(response.correctedCheckIn()).isEqualTo(Instant.parse("2026-06-15T09:00:00Z"));
        assertThat(response.actor()).isEqualTo("admin@example.com");
        assertThat(response.expectedVersion()).isEqualTo(previousVersion);
        assertThat(response.payrollLocked()).isFalse();

        DailyAttendance reloaded = dailyAttendanceRepository.findById(daily.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(AttendanceStatus.PRESENT);
        assertThat(reloaded.getFirstCheckIn()).isEqualTo(Instant.parse("2026-06-15T09:00:00Z"));
        assertThat(reloaded.getLateMinutes()).isZero();
        assertThat(reloaded.getVersion()).isGreaterThan(previousVersion);

        assertThat(auditRecordRepository
                .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                        organization.getId(), "ATTENDANCE_CORRECTION", response.id()))
                .extracting(record -> record.getAction())
                .containsExactly(AuditAction.CORRECTION_APPLIED);
    }

    @Test
    void correctingCheckOutRecomputesWorkedMinutes() {
        var response = correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Late departure recorded wrongly",
                        AttendanceStatus.LATE, null, Instant.parse("2026-06-15T18:00:00Z"),
                        daily.getVersion()));

        DailyAttendance reloaded = dailyAttendanceRepository.findById(daily.getId()).orElseThrow();
        assertThat(response.correctedCheckOut()).isEqualTo(Instant.parse("2026-06-15T18:00:00Z"));
        assertThat(reloaded.getWorkedMinutes()).isEqualTo(470);
        assertThat(reloaded.getLateMinutes()).isEqualTo(10);
    }

    @Test
    void correctedCheckInAfterRecordedCheckOutIsRejected() {
        long previousVersion = daily.getVersion();

        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Impossible arrival", AttendanceStatus.LATE,
                        Instant.parse("2026-06-15T18:00:00Z"), null, previousVersion)))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("after the recorded check-out");

        assertThat(correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                organization.getId(), org.springframework.data.domain.PageRequest.of(0, 10)))
                .isEmpty();
        assertThat(dailyAttendanceRepository.findById(daily.getId()).orElseThrow().getVersion())
                .isEqualTo(previousVersion);
    }

    @Test
    void correctedCheckOutBeforeRecordedCheckInIsRejected() {
        long previousVersion = daily.getVersion();

        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Impossible departure", AttendanceStatus.LATE,
                        null, Instant.parse("2026-06-15T08:00:00Z"), previousVersion)))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("before the recorded check-in");

        assertThat(correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                organization.getId(), org.springframework.data.domain.PageRequest.of(0, 10)))
                .isEmpty();
        assertThat(dailyAttendanceRepository.findById(daily.getId()).orElseThrow().getVersion())
                .isEqualTo(previousVersion);
    }

    @Test
    void staleVersionIsRejectedWithoutApplyingCorrection() {
        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Clock issue", AttendanceStatus.PRESENT,
                        null, null, daily.getVersion() + 1)))
                .isInstanceOf(StaleAttendanceVersionException.class);
        assertThat(correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                organization.getId(), org.springframework.data.domain.PageRequest.of(0, 10)))
                .isEmpty();
    }

    @Test
    void payrollLockedDatesCannotBeCorrected() {
        AttendanceSettings settings = settingsRepository.findByOrganizationId(
                organization.getId()).orElseThrow();
        settings.update("UTC", 0, CalculationPolicy.STANDARD,
                LocalTime.of(9, 0), LocalTime.of(17, 0), 60, "MON,TUE,WED,THU,FRI", WORK_DATE);
        settingsRepository.saveAndFlush(settings);

        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Payroll adjustment", AttendanceStatus.PRESENT,
                        null, null, daily.getVersion())))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
        assertThat(correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                organization.getId(), org.springframework.data.domain.PageRequest.of(0, 10)))
                .isEmpty();
        assertThat(dailyAttendanceRepository.findById(daily.getId()).orElseThrow().getStatus())
                .isEqualTo(AttendanceStatus.LATE);
    }

    @Test
    void crossTenantDailyRecordCannotBeCorrected() {
        Organization other = organization(organizationRepository, "correction-foreign");
        Employee foreign = employee(employeeRepository, other, "CORR-FOREIGN");
        settings(settingsRepository, other);
        recordingService.checkIn(other.getId(), "foreign@example.com", new PunchRequest(
                foreign.getId(), "foreign-in", Instant.parse("2026-06-15T09:00:00Z")));
        DailyAttendance foreignDaily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        other.getId(), foreign.getId(), WORK_DATE)
                .orElseThrow();

        assertThatThrownBy(() -> correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(foreignDaily.getId(), "Cross tenant", AttendanceStatus.PRESENT,
                        null, null, foreignDaily.getVersion())))
                .isInstanceOf(AttendanceNotFoundException.class);
    }

    @Test
    void correctionAndAuditHistoryAreTenantScopedAndValidated() {
        correctionService.correct(organization.getId(), "admin@example.com",
                new CorrectionRequest(daily.getId(), "Clock issue", AttendanceStatus.PRESENT,
                        null, null, daily.getVersion()));

        Organization other = organization(organizationRepository, "correction-history-other");
        Employee foreign = employee(employeeRepository, other, "CORR-HISTORY-FOREIGN");
        settings(settingsRepository, other);
        recordingService.checkIn(other.getId(), "foreign@example.com", new PunchRequest(
                foreign.getId(), "history-in", Instant.parse("2026-06-15T09:00:00Z")));
        DailyAttendance foreignDaily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        other.getId(), foreign.getId(), WORK_DATE)
                .orElseThrow();
        correctionService.correct(other.getId(), "foreign@example.com",
                new CorrectionRequest(foreignDaily.getId(), "Foreign reason",
                        AttendanceStatus.PRESENT, null, null, foreignDaily.getVersion()));

        PageResponse<?> own = correctionService.list(
                organization.getId(), daily.getId(), 0, 10);
        assertThat(own.totalElements()).isEqualTo(1);
        assertThat(correctionService.list(
                organization.getId(), foreignDaily.getId(), 0, 10).totalElements()).isZero();

        assertThat(queryService.audit(organization.getId(), "ATTENDANCE_CORRECTION", null,
                null, null, 0, 10).totalElements()).isEqualTo(1);
        assertThatThrownBy(() -> queryService.audit(organization.getId(), null, null,
                Instant.parse("2026-06-16T00:00:00Z"), Instant.parse("2026-06-15T00:00:00Z"), 0, 10))
                .isInstanceOf(InvalidAttendanceRequestException.class);
    }
}
