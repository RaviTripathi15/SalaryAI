import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './attendanceApi'
import { AttendanceApiError } from './attendanceApi'

const csrfMocks = vi.hoisted(() => ({
  getCsrfToken: vi.fn(),
}))

vi.mock('./organizationApi', async () => {
  const actual = await vi.importActual<typeof import('./organizationApi')>(
    './organizationApi',
  )

  return {
    ...actual,
    getCsrfToken: csrfMocks.getCsrfToken,
  }
})

const fetchMock = vi.fn()

function jsonResponse(payload: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => payload,
  } as Response
}

function page<T>(content: T[]): api.PageResponse<T> {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: 1,
    first: true,
    last: true,
  }
}

const dailyRecord: api.DailyAttendanceResponse = {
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

const punchResponse: api.PunchResponse = {
  eventId: 1,
  dailyAttendanceId: 12,
  eventType: 'CHECK_IN',
  employeeId: 11,
  workDate: '2026-06-15',
  occurredAt: '2026-06-15T09:00:00Z',
  timeZoneId: 'UTC',
  duplicateRequest: false,
  dailyAttendance: dailyRecord,
}

const settings: api.AttendanceSettingsResponse = {
  id: 1,
  timeZoneId: 'UTC',
  gracePeriodMinutes: 15,
  calculationPolicy: 'STANDARD',
  defaultStartTime: '09:00:00',
  defaultEndTime: '18:00:00',
  defaultBreakMinutes: 60,
  defaultWorkingDays: 'MON,TUE,WED,THU,FRI',
  payrollLockThrough: null,
  version: 3,
}

const schedule: api.ScheduleResponse = {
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

const assignment: api.ScheduleAssignmentResponse = {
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

const leaveType: api.LeaveTypeResponse = {
  id: 6,
  name: 'Annual',
  paid: true,
  active: true,
  version: 1,
}

const holiday: api.HolidayResponse = {
  id: 7,
  name: 'New Year',
  holidayDate: '2026-01-01',
  description: null,
  calendarName: null,
  version: 1,
}

const leaveRequest: api.LeaveRequestResponse = {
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

const correction: api.CorrectionResponse = {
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

async function expectApiError(
  operation: Promise<unknown>,
  status: number | null,
  message: string,
) {
  let captured: unknown
  try {
    await operation
  } catch (error) {
    captured = error
  }

  expect(captured).toBeInstanceOf(AttendanceApiError)
  const attendanceError = captured as AttendanceApiError
  expect(attendanceError.status).toBe(status)
  expect(attendanceError.message).toBe(message)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
  csrfMocks.getCsrfToken.mockResolvedValue({
    headerName: 'X-XSRF-TOKEN',
    token: 'csrf-token',
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

describe('attendanceApi read requests', () => {
  it('requests daily records with credentials, filters and pagination', async () => {
    fetchMock.mockResolvedValue(jsonResponse(page([dailyRecord])))
    const controller = new AbortController()

    const result = await api.listDailyAttendance(
      {
        page: 1,
        size: 10,
        employeeId: 11,
        fromDate: '2026-06-01',
        toDate: '2026-06-30',
        status: 'PRESENT',
        sortBy: 'workedMinutes',
        sortDirection: 'desc',
      },
      controller.signal,
    )

    expect(result.content).toEqual([dailyRecord])
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/organizations/attendance/daily?employeeId=11&fromDate=2026-06-01&toDate=2026-06-30&status=PRESENT&page=1&size=10&sortBy=workedMinutes&sortDirection=desc',
      expect.objectContaining({
        method: 'GET',
        credentials: 'include',
        signal: controller.signal,
      }),
    )
  })

  it('requests daily overview, status counts, a day record, monthly and audit data', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse(page([dailyRecord])))
      .mockResolvedValueOnce(jsonResponse([{ status: 'PRESENT', total: 3 }]))
      .mockResolvedValueOnce(jsonResponse(dailyRecord))
      .mockResolvedValueOnce(
        jsonResponse({
          year: 2026,
          month: 6,
          employeeId: null,
          totalDays: 30,
          statusCounts: { PRESENT: 20 },
          presentDays: 20,
          lateDays: 2,
          incompleteDays: 1,
        }),
      )
      .mockResolvedValueOnce(
        jsonResponse(
          page([
            {
              id: 10,
              entityType: 'ATTENDANCE_EVENT',
              entityId: 1,
              action: 'CHECK_IN',
              actor: 'admin@example.com',
              detail: 'Recorded',
              occurredAt: '2026-06-15T09:00:00Z',
            },
          ]),
        ),
      )

    await api.getDailyOverview({ date: '2026-06-15', page: 0, size: 20 })
    await api.getDailyStatusCounts('2026-06-15')
    await api.getDailyRecord(11, '2026-06-15')
    await api.getMonthlySummary({ year: 2026, month: 6 })
    await api.listAuditRecords({ page: 0, size: 20, entityType: 'ATTENDANCE_EVENT' })

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/attendance/daily/overview?date=2026-06-15&page=0&size=20',
      '/api/v1/organizations/attendance/daily/status-counts?date=2026-06-15',
      '/api/v1/organizations/attendance/daily/11/2026-06-15',
      '/api/v1/organizations/attendance/monthly?year=2026&month=6',
      '/api/v1/organizations/attendance/audit?entityType=ATTENDANCE_EVENT&page=0&size=20',
    ])
  })

  it('requests events, corrections, holidays, leave requests and configuration', async () => {
    fetchMock
      .mockResolvedValueOnce(
        jsonResponse(
          page([
            {
              id: 1,
              employeeId: 11,
              eventType: 'CHECK_IN',
              occurredAt: '2026-06-15T09:00:00Z',
              workDate: '2026-06-15',
              timeZoneId: 'UTC',
              createdAt: '2026-06-15T09:00:00Z',
            },
          ]),
        ),
      )
      .mockResolvedValueOnce(jsonResponse(page([correction])))
      .mockResolvedValueOnce(jsonResponse(page([holiday])))
      .mockResolvedValueOnce(jsonResponse(page([leaveRequest])))
      .mockResolvedValueOnce(jsonResponse(settings))
      .mockResolvedValueOnce(jsonResponse([schedule]))
      .mockResolvedValueOnce(jsonResponse([assignment]))
      .mockResolvedValueOnce(jsonResponse([leaveType]))
      .mockResolvedValueOnce(jsonResponse(leaveRequest))

    await api.listEvents({ page: 0, size: 20, employeeId: 11 })
    await api.listCorrections({ page: 0, size: 20, dailyAttendanceId: 12 })
    await api.listHolidays({ page: 0, size: 20, fromDate: '2026-01-01' })
    await api.listLeaveRequests({ page: 0, size: 20, status: 'PENDING' })
    await api.getAttendanceSettings()
    await api.listSchedules()
    await api.listAssignments(11)
    await api.listLeaveTypes()
    await api.getLeaveRequest(8)

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/attendance/events?employeeId=11&page=0&size=20',
      '/api/v1/organizations/attendance/corrections?dailyAttendanceId=12&page=0&size=20',
      '/api/v1/organizations/attendance/holidays?fromDate=2026-01-01&page=0&size=20',
      '/api/v1/organizations/attendance/leave-requests?status=PENDING&page=0&size=20',
      '/api/v1/organizations/attendance/settings',
      '/api/v1/organizations/attendance/schedules',
      '/api/v1/organizations/attendance/assignments?employeeId=11',
      '/api/v1/organizations/attendance/leave-types',
      '/api/v1/organizations/attendance/leave-requests/8',
    ])
  })

  it('preserves abort errors', async () => {
    const abortError = new DOMException('Aborted', 'AbortError')
    fetchMock.mockRejectedValue(abortError)

    await expect(api.getAttendanceSettings()).rejects.toBe(abortError)
  })
})

describe('attendanceApi mutations', () => {
  it('sends CSRF headers and JSON bodies for punches and corrections', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse(punchResponse, 200))
      .mockResolvedValueOnce(jsonResponse(punchResponse, 200))
      .mockResolvedValueOnce(jsonResponse(correction, 201))

    const punchRequest: api.PunchRequest = {
      employeeId: 11,
      idempotencyKey: 'key-1',
      occurredAt: null,
    }

    await api.checkIn(punchRequest)
    await api.checkOut(punchRequest)
    await api.createCorrection({
      dailyAttendanceId: 12,
      reason: 'Missed punch',
      correctedStatus: 'PRESENT',
      correctedCheckIn: null,
      correctedCheckOut: null,
      expectedVersion: 2,
    })

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/attendance/punches/check-in',
      '/api/v1/organizations/attendance/punches/check-out',
      '/api/v1/organizations/attendance/corrections',
    ])
    expect(fetchMock.mock.calls[0][1]).toEqual(
      expect.objectContaining({
        method: 'POST',
        credentials: 'include',
        headers: {
          'Content-Type': 'application/json',
          'X-XSRF-TOKEN': 'csrf-token',
        },
        body: JSON.stringify(punchRequest),
      }),
    )
    expect(csrfMocks.getCsrfToken).toHaveBeenCalledTimes(3)
  })

  it('sends CSRF headers for settings, schedules and assignments', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse(settings))
      .mockResolvedValueOnce(jsonResponse(schedule, 201))
      .mockResolvedValueOnce(jsonResponse(schedule))
      .mockResolvedValueOnce(jsonResponse(undefined, 204))
      .mockResolvedValueOnce(jsonResponse(assignment, 201))
      .mockResolvedValueOnce(jsonResponse(assignment))
      .mockResolvedValueOnce(jsonResponse(undefined, 204))

    await api.updateAttendanceSettings({
      timeZoneId: 'UTC',
      gracePeriodMinutes: 15,
      calculationPolicy: 'STANDARD',
      defaultStartTime: '09:00',
      defaultEndTime: '18:00',
      defaultBreakMinutes: 60,
      defaultWorkingDays: 'MON,TUE,WED,THU,FRI',
      payrollLockThrough: null,
      version: 3,
    })
    await api.createSchedule({
      name: 'Standard',
      startTime: '09:00',
      endTime: '18:00',
      breakMinutes: 60,
      workingDays: 'MON,TUE,WED,THU,FRI',
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      active: true,
      overnight: false,
      version: null,
    })
    await api.updateSchedule(4, {
      name: 'Standard',
      startTime: '09:00',
      endTime: '18:00',
      breakMinutes: 60,
      workingDays: 'MON,TUE,WED,THU,FRI',
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      active: true,
      overnight: false,
      version: 1,
    })
    await api.deleteSchedule(4, 1)
    await api.createAssignment({
      employeeId: 11,
      scheduleId: 4,
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      version: null,
    })
    await api.updateAssignment(5, {
      employeeId: 11,
      scheduleId: 4,
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      version: 1,
    })
    await api.deleteAssignment(5, 1)

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/attendance/settings',
      '/api/v1/organizations/attendance/schedules',
      '/api/v1/organizations/attendance/schedules/4',
      '/api/v1/organizations/attendance/schedules/4?version=1',
      '/api/v1/organizations/attendance/assignments',
      '/api/v1/organizations/attendance/assignments/5',
      '/api/v1/organizations/attendance/assignments/5?version=1',
    ])
    expect(fetchMock.mock.calls[3][1].method).toBe('DELETE')
    expect(fetchMock.mock.calls[3][1].credentials).toBe('include')
  })

  it('sends CSRF headers for leave types, holidays, requests and decisions', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse(leaveType, 201))
      .mockResolvedValueOnce(jsonResponse(leaveType))
      .mockResolvedValueOnce(jsonResponse(holiday, 201))
      .mockResolvedValueOnce(jsonResponse(holiday))
      .mockResolvedValueOnce(jsonResponse(undefined, 204))
      .mockResolvedValueOnce(jsonResponse(leaveRequest, 201))
      .mockResolvedValueOnce(jsonResponse(leaveRequest))
      .mockResolvedValueOnce(jsonResponse(leaveRequest))
      .mockResolvedValueOnce(jsonResponse(leaveRequest))

    await api.createLeaveType({ name: 'Annual', paid: true, active: true, version: null })
    await api.updateLeaveType(6, { name: 'Annual', paid: true, active: true, version: 1 })
    await api.createHoliday({ name: 'New Year', holidayDate: '2026-01-01', version: null })
    await api.updateHoliday(7, { name: 'New Year', holidayDate: '2026-01-01', version: 1 })
    await api.deleteHoliday(7, 1)
    await api.createLeaveRequest({
      employeeId: 11,
      leaveTypeId: 6,
      startDate: '2026-06-16',
      endDate: '2026-06-17',
      reason: 'Family event',
    })
    await api.approveLeaveRequest(8, 0)
    await api.rejectLeaveRequest(8, 0)
    await api.cancelLeaveRequest(8, 0)

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/attendance/leave-types',
      '/api/v1/organizations/attendance/leave-types/6',
      '/api/v1/organizations/attendance/holidays',
      '/api/v1/organizations/attendance/holidays/7',
      '/api/v1/organizations/attendance/holidays/7?version=1',
      '/api/v1/organizations/attendance/leave-requests',
      '/api/v1/organizations/attendance/leave-requests/8/approve',
      '/api/v1/organizations/attendance/leave-requests/8/reject',
      '/api/v1/organizations/attendance/leave-requests/8/cancel',
    ])
    expect(fetchMock.mock.calls[8][1].body).toBe(JSON.stringify({ version: 0 }))
  })
})

describe('attendanceApi error handling', () => {
  it('maps session, authorization and not-found failures to safe messages', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 401))
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 403))
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 404))

    await expectApiError(
      api.getAttendanceSettings(),
      401,
      'Your organization session is not active. Please sign in again.',
    )
    await expectApiError(
      api.getAttendanceSettings(),
      403,
      'This account is not authorized for the organization workspace.',
    )
    await expectApiError(api.getAttendanceSettings(), 404, 'Attendance record not found.')
  })

  it('surfaces known conflict and validation messages but hides unknown server details', async () => {
    fetchMock
      .mockResolvedValueOnce(
        jsonResponse({ error: 'Attendance for this work date is payroll locked.' }, 409),
      )
      .mockResolvedValueOnce(jsonResponse({ error: 'must not be blank' }, 400))
      .mockResolvedValueOnce(
        jsonResponse({ error: 'internal database host=secret' }, 409),
      )

    await expectApiError(
      api.createCorrection({
        dailyAttendanceId: 12,
        reason: 'r',
        correctedStatus: 'PRESENT',
        expectedVersion: 2,
      }),
      409,
      'Attendance for this work date is payroll locked.',
    )
    await expectApiError(
      api.checkIn({ employeeId: 11, idempotencyKey: 'key' }),
      400,
      'must not be blank',
    )
    await expectApiError(
      api.checkIn({ employeeId: 11, idempotencyKey: 'key' }),
      409,
      'Unable to record attendance. Please try again.',
    )
  })

  it('maps network and CSRF failures to safe messages', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    await expectApiError(
      api.getAttendanceSettings(),
      null,
      'Unable to complete the request. Please try again.',
    )

    csrfMocks.getCsrfToken.mockRejectedValueOnce(new Error('csrf unavailable'))
    await expectApiError(
      api.checkIn({ employeeId: 11, idempotencyKey: 'key' }),
      null,
      'Unable to initialize a secure request. Please try again.',
    )
  })

  it('rejects malformed successful responses', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ id: 'not-a-number' }))
    await expectApiError(
      api.getAttendanceSettings(),
      200,
      'Unable to load attendance information. Please try again.',
    )
  })
})
