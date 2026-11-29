package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.dto.PunchResponse;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;

/** Verifies punch serialization and idempotency across independent committed transactions. */
@SpringBootTest
@ActiveProfiles("test")
class AttendancePunchConcurrencyIntegrationTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private AttendanceEventRepository eventRepository;

    @Autowired
    private AttendanceAuditRecordRepository auditRecordRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private AttendanceRecordingService recordingService;

    private Organization organization;
    private Employee employee;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "punch-concurrency");
        employee = employee(employeeRepository, organization, "PUNCH-CONCURRENT");
        settings(settingsRepository, organization);
    }

    @AfterEach
    void tearDown() {
        auditRecordRepository.deleteAll(auditRecordRepository.findByOrganizationIdWithFilters(
                organization.getId(), null, null, null, null, Pageable.unpaged()).getContent());
        eventRepository.deleteAll(eventRepository.findByOrganizationIdWithFilters(
                organization.getId(), null, null, null, Pageable.unpaged()).getContent());
        dailyAttendanceRepository.deleteAll(dailyAttendanceRepository.findByOrganizationIdWithFilters(
                organization.getId(), null, null, null, null, Pageable.unpaged()).getContent());
        settingsRepository.findByOrganizationId(organization.getId())
                .ifPresent(settingsRepository::delete);
        employeeRepository.delete(employee);
        organizationRepository.delete(organization);
    }

    @Test
    void concurrentReplaysWithSameIdempotencyKeyCreateOnlyOneEvent() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            List<Future<PunchResponse>> futures = List.of(
                    executor.submit(() -> punchAfterBarrier(barrier, () -> recordingService.checkIn(
                            organization.getId(), "admin@example.com", new PunchRequest(
                                    employee.getId(), "concurrent-key",
                                    Instant.parse("2026-06-15T09:00:00Z"))))),
                    executor.submit(() -> punchAfterBarrier(barrier, () -> recordingService.checkIn(
                            organization.getId(), "admin@example.com", new PunchRequest(
                                    employee.getId(), "concurrent-key",
                                    Instant.parse("2026-06-15T11:00:00Z"))))));

            List<PunchResponse> responses = new ArrayList<>();
            for (Future<PunchResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(responses).filteredOn(PunchResponse::duplicateRequest).hasSize(1);
            PunchResponse inserted = responses.stream()
                    .filter(response -> !response.duplicateRequest())
                    .findFirst()
                    .orElseThrow();
            assertThat(responses).allSatisfy(response ->
                    assertThat(response.eventId()).isEqualTo(inserted.eventId()));
            assertThat(events()).hasSize(1);
            assertThat(dailyAttendanceRepository.findByOrganizationIdAndEmployeeIdAndWorkDate(
                    organization.getId(), employee.getId(), WORK_DATE)).isPresent();
            assertThat(auditRecordRepository
                    .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                            organization.getId(), "ATTENDANCE_EVENT", inserted.eventId()))
                    .hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDistinctCheckInsForOneEmployeeAllowOnlyOneOpenPunch() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try {
            List<Future<PunchOutcome>> futures = List.of(
                    executor.submit(() -> captureAfterBarrier(barrier, () -> recordingService.checkIn(
                            organization.getId(), "admin@example.com", new PunchRequest(
                                    employee.getId(), "concurrent-in-1",
                                    Instant.parse("2026-06-15T09:00:00Z"))))),
                    executor.submit(() -> captureAfterBarrier(barrier, () -> recordingService.checkIn(
                            organization.getId(), "admin@example.com", new PunchRequest(
                                    employee.getId(), "concurrent-in-2",
                                    Instant.parse("2026-06-15T10:00:00Z"))))));

            List<PunchOutcome> outcomes = new ArrayList<>();
            for (Future<PunchOutcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(outcomes).filteredOn(outcome -> outcome.failure() == null).hasSize(1);
            PunchOutcome rejected = outcomes.stream()
                    .filter(outcome -> outcome.failure() != null)
                    .findFirst()
                    .orElseThrow();
            assertThat(rejected.failure())
                    .isInstanceOf(AttendanceConflictException.class)
                    .hasMessageContaining("open check-in");
            assertThat(events()).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private List<AttendanceEvent> events() {
        return eventRepository.findByOrganizationIdAndEmployeeIdAndWorkDateOrderByOccurredAtAsc(
                organization.getId(), employee.getId(), WORK_DATE);
    }

    private static PunchResponse punchAfterBarrier(
            CyclicBarrier barrier, Supplier<PunchResponse> action) throws Exception {

        barrier.await(10, TimeUnit.SECONDS);
        return action.get();
    }

    private static PunchOutcome captureAfterBarrier(
            CyclicBarrier barrier, Supplier<PunchResponse> action) {

        try {
            barrier.await(10, TimeUnit.SECONDS);
            return new PunchOutcome(action.get(), null);
        } catch (Exception exception) {
            return new PunchOutcome(null, exception);
        }
    }

    private record PunchOutcome(PunchResponse response, Throwable failure) {
    }
}
