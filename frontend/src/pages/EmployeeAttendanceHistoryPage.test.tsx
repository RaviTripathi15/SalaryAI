import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import EmployeeAttendanceHistoryPage from './EmployeeAttendanceHistoryPage'
import {
  attendanceEmployees,
  attendancePage,
  sampleDaily,
  sampleEvent,
} from '../test/attendanceTestUtils'
import {
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  listDailyAttendance: vi.fn(),
  listEvents: vi.fn(),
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
    listDailyAttendance: apiMocks.listDailyAttendance,
    listEvents: apiMocks.listEvents,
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
    <EmployeeAttendanceHistoryPage />,
    '/organization/attendance/history',
    '/organization/attendance/history',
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
  apiMocks.listDailyAttendance.mockResolvedValue(attendancePage([sampleDaily]))
  apiMocks.listEvents.mockResolvedValue(attendancePage([sampleEvent]))
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('EmployeeAttendanceHistoryPage', () => {
  it('shows a loading state while history is pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listDailyAttendance.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading employee history...')
    view.unmount()
    pending.resolve(attendancePage([sampleDaily]))
  })

  it('renders daily records and raw punch events', async () => {
    const view = renderPage()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Calculated daily records')
    expect(text).toContain('Raw punch events')
    expect(text).toContain('Ada Lovelace')
    expect(text).toContain('Check in')

    view.unmount()
  })

  it('applies employee, date and status filters to both APIs', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'history-employee', '11')
    setInput(view.container, 'history-from', '2026-06-01')
    setInput(view.container, 'history-to', '2026-06-30')
    setSelect(view.container, 'history-status', 'PRESENT')
    await settle()

    expect(apiMocks.listDailyAttendance).toHaveBeenLastCalledWith(
      expect.objectContaining({
        employeeId: 11,
        fromDate: '2026-06-01',
        toDate: '2026-06-30',
        status: 'PRESENT',
        sortBy: 'workDate',
        sortDirection: 'desc',
      }),
      expect.any(AbortSignal),
    )
    expect(apiMocks.listEvents).toHaveBeenLastCalledWith(
      expect.objectContaining({
        employeeId: 11,
        fromDate: '2026-06-01',
        toDate: '2026-06-30',
      }),
      expect.any(AbortSignal),
    )

    view.unmount()
  })

  it('shows a safe not-found message', async () => {
    apiMocks.listDailyAttendance.mockRejectedValueOnce(
      new AttendanceApiError(404, 'Attendance record not found.'),
    )

    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Attendance record not found.')
    view.unmount()
  })
})
