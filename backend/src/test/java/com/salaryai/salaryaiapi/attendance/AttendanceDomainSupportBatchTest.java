package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.lock.BusinessLockService;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Guards that the batched payroll schedule lookup matches the single-date lookup. */
class AttendanceDomainSupportBatchTest {

    @Test
    void batchedWindowsMatchSingleDateResolution() {
        EmployeeScheduleAssignmentRepository assignmentRepository =
                mock(EmployeeScheduleAssignmentRepository.class);
        AttendanceDomainSupport support = new AttendanceDomainSupport(
                mock(BusinessLockService.class),
                mock(EmployeeRepository.class),
                mock(OrganizationRepository.class),
                mock(AttendanceSettingsRepository.class),
                mock(AttendanceScheduleRepository.class),
                assignmentRepository,
                mock(LeaveTypeRepository.class),
                mock(AttendanceAuditRecordRepository.class),
                mock(AttendanceEventRepository.class));

        Employee employee = mock(Employee.class);
        when(employee.getId()).thenReturn(11L);
        AttendanceSchedule schedule = mock(AttendanceSchedule.class);
        when(schedule.getName()).thenReturn("Early Shift");
        when(schedule.getStartTime()).thenReturn(LocalTime.of(6, 0));
        when(schedule.getEndTime()).thenReturn(LocalTime.of(14, 0));
        when(schedule.getBreakMinutes()).thenReturn(30);
        when(schedule.getWorkingDays()).thenReturn("MON,TUE,WED,THU,FRI");
        when(schedule.getEffectiveFrom()).thenReturn(LocalDate.of(2026, 1, 1));
        when(schedule.isOvernight()).thenReturn(false);

        EmployeeScheduleAssignment assignment = mock(EmployeeScheduleAssignment.class);
        when(assignment.getEmployee()).thenReturn(employee);
        when(assignment.getSchedule()).thenReturn(schedule);
        when(assignment.getEffectiveFrom()).thenReturn(LocalDate.of(2026, 1, 1));
        when(assignment.getEffectiveTo()).thenReturn(null);

        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 1, 31);
        when(assignmentRepository.findEffectiveAssignmentsForEmployees(
                eq(7L), eq(List.of(11L)), eq(from), eq(to)))
                .thenReturn(List.of(assignment));
        when(assignmentRepository.findEffectiveAssignments(
                eq(7L), eq(11L), any(LocalDate.class)))
                .thenReturn(List.of(assignment));

        AttendanceSettings settings = new AttendanceSettings(
                null, "UTC", 0, CalculationPolicy.STRICT,
                LocalTime.of(9, 0), LocalTime.of(17, 0), 60, "MON,TUE,WED,THU,FRI");

        Map<Long, Map<LocalDate, AttendanceDomainSupport.ScheduleWindow>> batched =
                support.resolveWindows(7L, List.of(11L), from, to, settings);

        assertThat(batched).containsOnlyKeys(11L);
        assertThat(batched.get(11L)).hasSize(31);
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            assertThat(batched.get(11L).get(date))
                    .usingRecursiveComparison()
                    .isEqualTo(support.resolveWindow(7L, 11L, date, settings));
        }
        verify(assignmentRepository, times(1)).findEffectiveAssignmentsForEmployees(
                7L, List.of(11L), from, to);
    }
}
