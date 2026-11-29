import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import DailyAttendancePage from './DailyAttendancePage'
import {
  attendanceEmployees,
  attendancePage,
  sampleDaily,
  sampleStatusCounts,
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
  getDailyStatusCounts: vi.fn(),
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
    getDailyStatusCounts: apiMocks.getDailyStatusCounts,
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
    <DailyAttendancePage />,
    '/organization/attendance/daily',
    '/organization/attendance/daily',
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
  apiMocks.getDailyStatusCounts.mockResolvedValue(sampleStatusCounts)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('DailyAttendancePage', () => {
  it('shows a loading state while daily records are pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listDailyAttendance.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Loading daily attendance...')
    expect(view.container.querySelector('.attendance-metrics')?.textContent).toContain('—')
    view.unmount()
    pending.resolve(attendancePage([sampleDaily]))
  })

  it('renders rows and uses the selected filters in the backend request', async () => {
    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Ada Lovelace')
    expect(pageText(view.container)).toContain('EMP-001')
    expect(pageText(view.container)).toContain('Present')

    setInput(view.container, 'daily-date', '2026-06-20')
    setSelect(view.container, 'daily-employee', '11')
    setSelect(view.container, 'daily-status', 'LATE')
    setSelect(view.container, 'daily-sort-field', 'workedMinutes')
    setSelect(view.container, 'daily-sort-direction', 'desc')
    setSelect(view.container, 'daily-page-size', '10')
    await settle()

    expect(apiMocks.listDailyAttendance).toHaveBeenLastCalledWith(
      expect.objectContaining({
        page: 0,
        size: 10,
        sortBy: 'workedMinutes',
        sortDirection: 'desc',
        employeeId: 11,
        fromDate: '2026-06-20',
        toDate: '2026-06-20',
        status: 'LATE',
      }),
      expect.any(AbortSignal),
    )
    expect(apiMocks.getDailyStatusCounts).toHaveBeenLastCalledWith(
      '2026-06-20',
      expect.any(AbortSignal),
    )

    view.unmount()
  })

  it('shows a clear empty state', async () => {
    apiMocks.listDailyAttendance.mockResolvedValue(
      attendancePage([], { totalElements: 0, totalPages: 0 }),
    )
    apiMocks.getDailyStatusCounts.mockResolvedValue([])

    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain(
      'No daily attendance records match these filters.',
    )
    view.unmount()
  })

  it('redirects on 401 and hides backend details on other failures', async () => {
    apiMocks.listDailyAttendance.mockRejectedValueOnce(
      new AttendanceApiError(401, 'session expired'),
    )
    const unauthorized = renderPage()
    await settle()
    expect(pageText(unauthorized.container)).toContain('Sign in page')
    unauthorized.unmount()

    apiMocks.listDailyAttendance.mockRejectedValueOnce(
      new AttendanceApiError(500, 'jdbc:url=secret'),
    )
    const failed = renderPage()
    await settle()
    expect(pageText(failed.container)).toContain(
      'Unable to load attendance information. Please try again.',
    )
    expect(pageText(failed.container)).not.toContain('jdbc:url=secret')
    failed.unmount()
  })
})
