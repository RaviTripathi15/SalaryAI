package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.LeaveTypeRequest;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Source-level audit check for leave-type updates (no database required). */
@ExtendWith(MockitoExtension.class)
class LeaveTypeUpdateAuditTest {

    @Mock
    private AttendanceSettingsRepository settingsRepository;

    @Mock
    private AttendanceScheduleRepository scheduleRepository;

    @Mock
    private EmployeeScheduleAssignmentRepository assignmentRepository;

    @Mock
    private LeaveTypeRepository leaveTypeRepository;

    @Mock
    private AttendanceDomainSupport support;

    @Mock
    private PayrollPeriodRepository payrollPeriodRepository;

    private AttendanceConfigurationService service;

    @BeforeEach
    void setUp() {
        service = new AttendanceConfigurationService(
                settingsRepository,
                scheduleRepository,
                assignmentRepository,
                leaveTypeRepository,
                support,
                payrollPeriodRepository);
    }

    @Test
    void leaveTypeUpdateWritesTenantScopedAuditRecord() {
        Long organizationId = 7L;
        Long leaveTypeId = 9L;
        LeaveType leaveType = mock(LeaveType.class);
        when(support.requireLeaveType(organizationId, leaveTypeId)).thenReturn(leaveType);
        when(leaveTypeRepository.existsByNameAndOrganizationIdAndIdNot(
                "Vacation", organizationId, leaveTypeId)).thenReturn(false);
        when(leaveType.getId()).thenReturn(leaveTypeId);
        when(leaveType.getName()).thenReturn("Vacation");
        when(leaveTypeRepository.saveAndFlush(leaveType)).thenReturn(leaveType);

        service.updateLeaveType(
                organizationId,
                leaveTypeId,
                "admin@example.com",
                new LeaveTypeRequest("Vacation", true, false, 3L));

        verify(support).audit(
                eq(organizationId),
                eq("LEAVE_TYPE"),
                eq(leaveTypeId),
                eq(AuditAction.LEAVE_TYPE_UPDATED),
                eq("admin@example.com"),
                eq("Leave type Vacation updated."));
    }
}
