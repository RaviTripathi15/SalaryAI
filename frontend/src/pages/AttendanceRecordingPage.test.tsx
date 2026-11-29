import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import AttendanceRecordingPage from './AttendanceRecordingPage'
import {
  attendanceEmployees,
  attendancePage,
  sampleDaily,
  sampleEvent,
  sampleSettings,
} from '../test/attendanceTestUtils'
import {
  click,
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  checkIn: vi.fn(),
  checkOut: vi.fn(),
  listEvents: vi.fn(),
  getAttendanceSettings: vi.fn(),
  listEmployees: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return {
    ...actual,
    checkIn: apiMocks.checkIn,
    checkOut: apiMocks.checkOut,
    listEvents: apiMocks.listEvents,
    getAttendanceSettings: apiMocks.getAttendanceSettings,
  }
})

vi.mock('../api/employeeApi', async () => {
  const actual = await vi.importActual<typeof import('../api/employeeApi')>(
    '../api/employeeApi',
  )
  return { ...actual, listEmployees: apiMocks.listEmployees }
})

vi.mock('../api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationApi')>(
    '../api/organizationApi',
  )
  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
    logoutOrganization: apiMocks.logoutOrganization,
  }
})

function renderPage() {
  return renderEmployeeRoute(
    <AttendanceRecordingPage />,
    '/organization/attendance/recording',
    '/organization/attendance/recording',
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  apiMocks.getCurrentOrganization.mockResolvedValue({
    id: 7,
    name: 'Acme',
    email: 'acme@example.com',
    role: 'ORGANIZATION_ADMIN',
  })
  apiMocks.listEmployees.mockResolvedValue(attendanceEmployees())
  apiMocks.getAttendanceSettings.mockResolvedValue(sampleSettings)
  apiMocks.listEvents.mockResolvedValue(attendancePage([sampleEvent]))
  apiMocks.checkIn.mockResolvedValue({
    eventId: 21,
    dailyAttendanceId: 12,
    eventType: 'CHECK_IN',
    employeeId: 11,
    workDate: '2026-06-15',
    occurredAt: '2026-06-15T09:00:00Z',
    timeZoneId: 'Asia/Kolkata',
    duplicateRequest: false,
    dailyAttendance: sampleDaily,
  })
  apiMocks.checkOut.mockResolvedValue({
    eventId: 22,
    dailyAttendanceId: 12,
    eventType: 'CHECK_OUT',
    employeeId: 11,
    workDate: '2026-06-15',
    occurredAt: '2026-06-15T18:00:00Z',
    timeZoneId: 'Asia/Kolkata',
    duplicateRequest: true,
    dailyAttendance: sampleDaily,
  })
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('AttendanceRecordingPage', () => {
  it('shows a loading state while events are pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listEvents.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading punch events...')
    view.unmount()
    pending.resolve(attendancePage([sampleEvent]))
  })

  it('validates employee and idempotency key before recording', async () => {
    const view = renderPage()
    await settle()

    expect(apiMocks.listEmployees).toHaveBeenCalledWith(
      expect.objectContaining({ status: 'ACTIVE' }),
      expect.any(AbortSignal),
    )
    click(view.container, '.attendance-actions button:first-child')
    expect(pageText(view.container)).toContain(
      'Select an employee before recording attendance.',
    )

    setSelect(view.container, 'punch-employee', '11')
    click(view.container, '.attendance-actions button:first-child')
    expect(pageText(view.container)).toContain(
      'Provide an idempotency key so repeated submissions are safe.',
    )
    expect(apiMocks.checkIn).not.toHaveBeenCalled()

    view.unmount()
  })

  it('requires confirmation and records a check-in with an idempotency key', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'punch-employee', '11')
    setInput(view.container, 'punch-idempotency-key', 'key-123')
    click(view.container, '.attendance-actions button:first-child')

    expect(pageText(view.container)).toContain('Confirm check-in')
    expect(apiMocks.checkIn).not.toHaveBeenCalled()

    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.checkIn).toHaveBeenCalledWith({
      employeeId: 11,
      idempotencyKey: 'key-123',
      occurredAt: null,
    })
    expect(pageText(view.container)).toContain('Check-in recorded successfully.')
    expect(apiMocks.listEvents.mock.calls.length).toBeGreaterThanOrEqual(2)

    view.unmount()
  })

  it('explains that payroll locks block punches on locked work dates', async () => {
    apiMocks.getAttendanceSettings.mockResolvedValue({
      ...sampleSettings,
      payrollLockThrough: '2026-06-01',
    })
    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Punches for locked work dates are blocked')
    expect(pageText(view.container)).toContain('replays are checked against their original work date')
    view.unmount()
  })

  it('shows duplicate-request and conflict messages safely', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'punch-employee', '11')
    setInput(view.container, 'punch-idempotency-key', 'dup-key')
    click(view.container, '.attendance-actions button:last-child')
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.checkOut).toHaveBeenCalledWith({
      employeeId: 11,
      idempotencyKey: 'dup-key',
      occurredAt: null,
    })
    expect(pageText(view.container)).toContain('Duplicate check-out was ignored safely.')

    apiMocks.checkOut.mockRejectedValueOnce(
      new AttendanceApiError(409, 'This employee already has an open check-in for the work date.'),
    )
    setInput(view.container, 'punch-idempotency-key', 'conflict-key')
    click(view.container, '.attendance-actions button:last-child')
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(pageText(view.container)).toContain(
      'This employee already has an open check-in for the work date.',
    )
    view.unmount()
  })
})
