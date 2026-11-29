package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.HolidayRequest;
import com.salaryai.salaryaiapi.attendance.dto.LeaveRequestCreate;
import com.salaryai.salaryaiapi.attendance.dto.LeaveRequestResponse;
import com.salaryai.salaryaiapi.attendance.dto.LeaveTypeRequest;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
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

import java.time.LocalDate;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.leaveType;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LeaveAndHolidayIntegrationTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private LeaveTypeRepository leaveTypeRepository;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private HolidayRepository holidayRepository;

    @Autowired
    private AttendanceAuditRecordRepository auditRecordRepository;

    @Autowired
    private LeaveService leaveService;

    @Autowired
    private HolidayService holidayService;

    @Autowired
    private AttendanceConfigurationService configurationService;

    private Organization organization;
    private Employee employee;
    private LeaveType leaveType;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "leave-holiday");
        employee = employee(employeeRepository, organization, "LEAVE-1");
        leaveType = leaveType(leaveTypeRepository, organization, "Casual");
        settings(settingsRepository, organization);
    }

    @Test
    void leaveCreationRequiresReasonAndValidDateRange() {
        assertThatThrownBy(() -> createLeave(WORK_DATE, WORK_DATE, "  "))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("Reason is required");
        assertThatThrownBy(() -> createLeave(WORK_DATE, WORK_DATE.minusDays(1), "Family"))
                .isInstanceOf(InvalidAttendanceRequestException.class)
                .hasMessageContaining("End date must not be before start date");
    }

    @Test
    void leaveOverlapsAreRejectedForPendingAndApprovedButNotRejectedOrCancelled() {
        var first = createLeave(WORK_DATE, WORK_DATE.plusDays(2), "Family");

        assertThatThrownBy(() -> createLeave(WORK_DATE.plusDays(1), WORK_DATE.plusDays(3), "Trip"))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("overlapping");

        leaveService.reject(organization.getId(), first.id(), "admin@example.com", first.version());
        var replacement = createLeave(WORK_DATE.plusDays(1), WORK_DATE.plusDays(3), "Trip");
        assertThat(replacement.status()).isEqualTo(LeaveStatus.PENDING);

        leaveService.cancel(
                organization.getId(), replacement.id(), "admin@example.com", replacement.version());
        var adjacent = createLeave(WORK_DATE.plusDays(4), WORK_DATE.plusDays(5), "Adjacent");
        assertThat(adjacent.status()).isEqualTo(LeaveStatus.PENDING);
    }

    @Test
    void leaveDecisionsEnforcePendingStateAndVersionAndRecordDecision() {
        var created = createLeave(WORK_DATE, WORK_DATE.plusDays(1), "Family");

        assertThatThrownBy(() -> leaveService.approve(
                organization.getId(), created.id(), "admin@example.com", created.version() + 1))
                .isInstanceOf(StaleAttendanceVersionException.class);

        var approved = leaveService.approve(
                organization.getId(), created.id(), "admin@example.com", created.version());
        assertThat(approved.status()).isEqualTo(LeaveStatus.APPROVED);
        assertThat(approved.decidedBy()).isEqualTo("admin@example.com");
        assertThat(approved.decidedAt()).isNotNull();

        assertThatThrownBy(() -> leaveService.reject(
                organization.getId(), created.id(), "admin@example.com", approved.version()))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("Only pending leave requests");

        assertThat(auditRecordRepository
                .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                        organization.getId(), "LEAVE_REQUEST", created.id()))
                .extracting(record -> record.getAction())
                .containsExactlyInAnyOrder(AuditAction.LEAVE_APPROVED, AuditAction.LEAVE_REQUEST_CREATED);
    }

    @Test
    void rejectedAndCancelledLeavesKeepTheirAuditTrail() {
        var rejected = createLeave(WORK_DATE, WORK_DATE, "Sick");
        var rejectedResult = leaveService.reject(
                organization.getId(), rejected.id(), "admin@example.com", rejected.version());
        assertThat(rejectedResult.status()).isEqualTo(LeaveStatus.REJECTED);

        var cancelled = createLeave(WORK_DATE.plusDays(3), WORK_DATE.plusDays(3), "Personal");
        var cancelledResult = leaveService.cancel(
                organization.getId(), cancelled.id(), "admin@example.com", cancelled.version());
        assertThat(cancelledResult.status()).isEqualTo(LeaveStatus.CANCELLED);

        assertThat(auditRecordRepository
                .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                        organization.getId(), "LEAVE_REQUEST", rejected.id()))
                .extracting(record -> record.getAction())
                .contains(AuditAction.LEAVE_REJECTED);
        assertThat(auditRecordRepository
                .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                        organization.getId(), "LEAVE_REQUEST", cancelled.id()))
                .extracting(record -> record.getAction())
                .contains(AuditAction.LEAVE_CANCELLED);
    }

    @Test
    void inactiveLeaveTypeCannotBeUsed() {
        LeaveTypeRequest request = new LeaveTypeRequest(
                leaveType.getName(), false, false, leaveType.getVersion());
        configurationService.updateLeaveType(organization.getId(), leaveType.getId(), "admin@example.com", request);

        assertThatThrownBy(() -> createLeave(WORK_DATE, WORK_DATE, "Family"))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("not active");
    }

    @Test
    void leaveListsAreFilteredAndOrganizationScoped() {
        Organization other = organization(organizationRepository, "leave-foreign");
        Employee foreign = employee(employeeRepository, other, "LEAVE-FOREIGN");
        LeaveType foreignType = leaveType(leaveTypeRepository, other, "Foreign");
        var own = createLeave(WORK_DATE, WORK_DATE.plusDays(1), "Family");
        var foreignLeave = AttendanceTestFixtures.leaveRequest(leaveRequestRepository, other,
                foreign, foreignType, WORK_DATE, WORK_DATE, LeaveStatus.PENDING);

        PageResponse<?> pending = leaveService.list(
                organization.getId(), employee.getId(), LeaveStatus.PENDING,
                WORK_DATE, WORK_DATE.plusDays(1), 0, 20);
        assertThat(pending.totalElements()).isEqualTo(1);
        assertThat(leaveService.list(
                organization.getId(), foreign.getId(), null, null, null, 0, 20).totalElements())
                .isZero();
        assertThatThrownBy(() -> leaveService.get(organization.getId(), foreignLeave.getId()))
                .isInstanceOf(AttendanceNotFoundException.class);
        assertThatThrownBy(() -> leaveService.approve(
                organization.getId(), foreignLeave.getId(), "admin@example.com", foreignLeave.getVersion()))
                .isInstanceOf(AttendanceNotFoundException.class);
        assertThat(leaveService.get(organization.getId(), own.id()).reason()).isEqualTo("Family");
    }

    @Test
    void crossTenantEmployeeAndLeaveTypeAreRejectedOnCreation() {
        Organization other = organization(organizationRepository, "leave-cross");
        Employee foreign = employee(employeeRepository, other, "LEAVE-CROSS");
        LeaveType foreignType = leaveType(leaveTypeRepository, other, "Cross");

        assertThatThrownBy(() -> leaveService.create(organization.getId(), "admin@example.com",
                new LeaveRequestCreate(foreign.getId(), leaveType.getId(),
                        WORK_DATE, WORK_DATE, "Family")))
                .isInstanceOf(AttendanceNotFoundException.class);
        assertThatThrownBy(() -> leaveService.create(organization.getId(), "admin@example.com",
                new LeaveRequestCreate(employee.getId(), foreignType.getId(),
                        WORK_DATE, WORK_DATE, "Family")))
                .isInstanceOf(AttendanceNotFoundException.class);
    }

    @Test
    void holidaysAreUniquePerOrganizationDateAndImmutableInHistory() {
        HolidayRequest request = new HolidayRequest(
                "Founder Day", WORK_DATE, "Description", "default", null);
        var created = holidayService.create(organization.getId(), "admin@example.com", request);

        assertThatThrownBy(() -> holidayService.create(
                organization.getId(), "admin@example.com", request))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("already exists");

        var future = WORK_DATE.plusDays(10);
        var updated = holidayService.update(organization.getId(), created.id(), "admin@example.com",
                new HolidayRequest("Renamed", future, null, null, created.version()));
        assertThat(updated.name()).isEqualTo("Renamed");
        assertThat(updated.holidayDate()).isEqualTo(future);

        assertThatThrownBy(() -> holidayService.delete(
                organization.getId(), created.id(), "admin@example.com", updated.version()))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("Past holidays");

        PageResponse<?> listed = holidayService.list(
                organization.getId(), future, future, 0, 10);
        assertThat(listed.totalElements()).isEqualTo(1);
    }

    @Test
    void holidayOperationsAreTenantScoped() {
        Organization other = organization(organizationRepository, "holiday-cross");
        var foreign = AttendanceTestFixtures.holiday(
                holidayRepository, other, WORK_DATE.plusDays(20));

        assertThatThrownBy(() -> holidayService.update(organization.getId(), foreign.getId(),
                "admin@example.com",
                new HolidayRequest("Stolen", foreign.getHolidayDate(), null, null, foreign.getVersion())))
                .isInstanceOf(AttendanceNotFoundException.class);
        assertThatThrownBy(() -> holidayService.delete(
                organization.getId(), foreign.getId(), "admin@example.com", foreign.getVersion()))
                .isInstanceOf(AttendanceNotFoundException.class);
        assertThat(holidayService.list(
                organization.getId(), null, null, 0, 20).totalElements()).isZero();
    }

    @Test
    void correctFutureHolidayCanBeDeletedAndAuditRecordsAreScoped() {
        LocalDate future = LocalDate.now().plusDays(30);
        var created = holidayService.create(organization.getId(), "admin@example.com",
                new HolidayRequest("Future Day", future, null, null, null));

        assertThat(auditRecordRepository
                .findAllByOrganizationIdAndEntityTypeAndEntityIdOrderByOccurredAtDesc(
                        organization.getId(), "HOLIDAY", created.id()))
                .extracting(record -> record.getAction())
                .contains(AuditAction.HOLIDAY_CREATED);

        holidayService.delete(organization.getId(), created.id(), "admin@example.com", created.version());
        assertThat(holidayRepository.findByIdAndOrganizationId(
                created.id(), organization.getId())).isEmpty();
    }

    private LeaveRequestResponse createLeave(LocalDate from, LocalDate to, String reason) {
        return leaveService.create(organization.getId(), "admin@example.com",
                new LeaveRequestCreate(employee.getId(), leaveType.getId(), from, to, reason));
    }
}
