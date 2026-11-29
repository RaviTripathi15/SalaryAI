import type {
  AttendanceEventResponse,
  AttendanceSettingsResponse,
  AuditRecordResponse,
  CorrectionResponse,
  DailyAttendanceResponse,
  HolidayResponse,
  LeaveRequestResponse,
  LeaveTypeResponse,
  MonthlySummaryResponse,
  PageResponse,
  ScheduleAssignmentResponse,
  ScheduleResponse,
  StatusCountResponse,
} from '../api/attendanceApi'
import type { EmployeePage } from '../api/employeeApi'
import { employeePage } from './employeeTestUtils'

export const sampleDaily: DailyAttendanceResponse = {
  id: 12,
  employeeId: 11,
  employeeCode: 'EMP-001',
  employeeName: 'Ada Lovelace',
  workDate: '2026-06-15',
  status: 'PRESENT',
  scheduledStart: '2026-06-15T09:00:00Z',
  scheduledEnd: '2026-06-15T18:00:00Z',
  firstCheckIn: '2026-06-15T09:00:00Z',
  lastCheckOut: '2026-06-15T18:00:00Z',
  workedMinutes: 480,
  lateMinutes: 0,
  breakMinutes: 60,
  version: 2,
}

export const sampleEvent: AttendanceEventResponse = {
  id: 21,
  employeeId: 11,
  eventType: 'CHECK_IN',
  occurredAt: '2026-06-15T09:00:00Z',
  workDate: '2026-06-15',
  timeZoneId: 'UTC',
  createdAt: '2026-06-15T09:00:00Z',
}

export const sampleSettings: AttendanceSettingsResponse = {
  id: 1,
  timeZoneId: 'Asia/Kolkata',
  gracePeriodMinutes: 15,
  calculationPolicy: 'STANDARD',
  defaultStartTime: '09:00:00',
  defaultEndTime: '18:00:00',
  defaultBreakMinutes: 60,
  defaultWorkingDays: 'MON,TUE,WED,THU,FRI',
  payrollLockThrough: null,
  version: 3,
}

export const sampleSchedule: ScheduleResponse = {
  id: 4,
  name: 'Standard',
  startTime: '09:00:00',
  endTime: '18:00:00',
  breakMinutes: 60,
  workingDays: 'MON,TUE,WED,THU,FRI',
  effectiveFrom: '2026-01-01',
  effectiveTo: null,
  active: true,
  overnight: false,
  version: 1,
}

export const sampleAssignment: ScheduleAssignmentResponse = {
  id: 5,
  employeeId: 11,
  employeeCode: 'EMP-001',
  employeeName: 'Ada Lovelace',
  scheduleId: 4,
  scheduleName: 'Standard',
  effectiveFrom: '2026-01-01',
  effectiveTo: null,
  version: 1,
}

export const sampleLeaveType: LeaveTypeResponse = {
  id: 6,
  name: 'Annual',
  paid: true,
  active: true,
  version: 1,
}

export const sampleHoliday: HolidayResponse = {
  id: 7,
  name: 'Republic Day',
  holidayDate: '2026-01-26',
  description: 'National holiday',
  calendarName: 'India',
  version: 1,
}

export const sampleLeaveRequest: LeaveRequestResponse = {
  id: 8,
  employeeId: 11,
  employeeCode: 'EMP-001',
  employeeName: 'Ada Lovelace',
  leaveTypeId: 6,
  leaveTypeName: 'Annual',
  paid: true,
  startDate: '2026-06-16',
  endDate: '2026-06-17',
  reason: 'Family event',
  status: 'PENDING',
  decidedBy: null,
  decidedAt: null,
  version: 0,
}

export const sampleCorrection: CorrectionResponse = {
  id: 9,
  dailyAttendanceId: 12,
  employeeId: 11,
  reason: 'Missed punch',
  previousStatus: 'INCOMPLETE',
  correctedStatus: 'PRESENT',
  previousCheckIn: null,
  previousCheckOut: null,
  correctedCheckIn: '2026-06-15T09:00:00Z',
  correctedCheckOut: '2026-06-15T18:00:00Z',
  expectedVersion: 2,
  actor: 'admin@example.com',
  correctedAt: '2026-06-16T09:00:00Z',
  payrollLocked: false,
}

export const sampleAudit: AuditRecordResponse = {
  id: 10,
  entityType: 'ATTENDANCE_EVENT',
  entityId: 21,
  action: 'CHECK_IN',
  actor: 'admin@example.com',
  detail: 'Recorded check-in',
  occurredAt: '2026-06-15T09:00:00Z',
}

export const sampleStatusCounts: StatusCountResponse[] = [
  { status: 'PRESENT', total: 4 },
  { status: 'LATE', total: 1 },
]

export const sampleMonthly: MonthlySummaryResponse = {
  year: 2026,
  month: 6,
  employeeId: null,
  totalDays: 30,
  statusCounts: { PRESENT: 20, LATE: 2, INCOMPLETE: 1 },
  presentDays: 20,
  lateDays: 2,
  incompleteDays: 1,
}

export function attendancePage<T>(content: T[], overrides: Partial<PageResponse<T>> = {}): PageResponse<T> {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: 1,
    first: true,
    last: true,
    ...overrides,
  }
}

export function attendanceEmployees(): EmployeePage {
  return employeePage()
}
