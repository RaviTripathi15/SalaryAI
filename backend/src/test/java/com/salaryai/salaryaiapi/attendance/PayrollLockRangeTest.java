package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.lock.BusinessLockService;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Range-level payroll-lock regression tests; no Spring context or database is needed. */
class PayrollLockRangeTest {

    private static final LocalDate LOCK_THROUGH = LocalDate.of(2026, 6, 10);

    @Test
    void rejectsLockedDateStrictlyInsideRange() {
        AttendanceSettings settings = settings("inside-tenant", LOCK_THROUGH);

        assertThatThrownBy(() -> support().requirePayrollUnlockedRange(
                settings, LOCK_THROUGH.minusDays(1), LOCK_THROUGH.plusDays(2)))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
    }

    @Test
    void rejectsRangeStartingOnLockThroughDate() {
        AttendanceSettings settings = settings("from-tenant", LOCK_THROUGH);

        assertThatThrownBy(() -> support().requirePayrollUnlockedRange(
                settings, LOCK_THROUGH, LOCK_THROUGH.plusDays(3)))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
    }

    @Test
    void rejectsRangeEndingOnLockThroughDate() {
        AttendanceSettings settings = settings("to-tenant", LOCK_THROUGH);

        assertThatThrownBy(() -> support().requirePayrollUnlockedRange(
                settings, LOCK_THROUGH.minusDays(3), LOCK_THROUGH))
                .isInstanceOf(AttendanceConflictException.class)
                .hasMessageContaining("payroll locked");
    }

    @Test
    void rejectsNullAndInvertedRangesAsInvalidRequests() {
        AttendanceDomainSupport support = support();
        AttendanceSettings settings = settings("invalid-tenant", LOCK_THROUGH);

        assertThatThrownBy(() -> support.requirePayrollUnlockedRange(
                settings, null, LOCK_THROUGH.plusDays(1)))
                .isInstanceOf(InvalidAttendanceRequestException.class);
        assertThatThrownBy(() -> support.requirePayrollUnlockedRange(
                settings, LOCK_THROUGH.minusDays(1), null))
                .isInstanceOf(InvalidAttendanceRequestException.class);
        assertThatThrownBy(() -> support.requirePayrollUnlockedRange(
                settings, LOCK_THROUGH.plusDays(2), LOCK_THROUGH.plusDays(1)))
                .isInstanceOf(InvalidAttendanceRequestException.class);
    }

    @Test
    void allowsRangeStrictlyAfterLockThroughDate() {
        AttendanceSettings settings = settings("unlocked-tenant", LOCK_THROUGH);

        assertThatCode(() -> support().requirePayrollUnlockedRange(
                settings, LOCK_THROUGH.plusDays(1), LOCK_THROUGH.plusDays(5)))
                .doesNotThrowAnyException();
    }

    @Test
    void allowsRangeWhenLockThroughIsNotConfigured() {
        AttendanceSettings settings = settings("no-lock-tenant", null);
        LocalDate from = LOCK_THROUGH.minusDays(5);

        assertThatCode(() -> support().requirePayrollUnlockedRange(
                settings, from, LOCK_THROUGH.plusDays(5)))
                .doesNotThrowAnyException();
    }

    @Test
    void checkUsesOnlyTheSuppliedTenantsSettings() {
        AttendanceSettings locked = settings("locked-tenant", LOCK_THROUGH);
        AttendanceSettings unlocked = settings("other-tenant", null);
        LocalDate from = LOCK_THROUGH;
        LocalDate to = LOCK_THROUGH.plusDays(2);

        assertThatThrownBy(() -> support().requirePayrollUnlockedRange(locked, from, to))
                .isInstanceOf(AttendanceConflictException.class);
        assertThatCode(() -> support().requirePayrollUnlockedRange(unlocked, from, to))
                .doesNotThrowAnyException();
    }

    private static AttendanceSettings settings(String tenant, LocalDate lockThrough) {
        Organization organization = new Organization(
                "Attendance " + tenant,
                tenant + "@example.com",
                "5550100",
                "test-hash");
        AttendanceSettings settings = new AttendanceSettings(
                organization,
                "UTC",
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI");
        settings.update(
                "UTC",
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI",
                lockThrough);
        return settings;
    }

    private static AttendanceDomainSupport support() {
        return new AttendanceDomainSupport(
                mock(BusinessLockService.class),
                mock(EmployeeRepository.class),
                mock(OrganizationRepository.class),
                mock(AttendanceSettingsRepository.class),
                mock(AttendanceScheduleRepository.class),
                mock(EmployeeScheduleAssignmentRepository.class),
                mock(LeaveTypeRepository.class),
                mock(AttendanceAuditRecordRepository.class),
                mock(AttendanceEventRepository.class));
    }
}
