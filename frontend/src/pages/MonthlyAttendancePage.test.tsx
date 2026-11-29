import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import MonthlyAttendancePage from './MonthlyAttendancePage'
import { attendanceEmployees, sampleMonthly } from '../test/attendanceTestUtils'
import {
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  getMonthlySummary: vi.fn(),
  listEmployees: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return { ...actual, getMonthlySummary: apiMocks.getMonthlySummary }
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
    <MonthlyAttendancePage />,
    '/organization/attendance/monthly',
    '/organization/attendance/monthly',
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
  apiMocks.getMonthlySummary.mockResolvedValue(sampleMonthly)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('MonthlyAttendancePage', () => {
  it('shows a loading state while the summary is pending', async () => {
    const pending = deferred<typeof sampleMonthly>()
    apiMocks.getMonthlySummary.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading monthly summary...')
    view.unmount()
    pending.resolve(sampleMonthly)
  })

  it('renders monthly headline and status counts', async () => {
    const view = renderPage()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Total days')
    expect(text).toContain('30')
    expect(text).toContain('Present days')
    expect(text).toContain('20')
    expect(text).toContain('Late days')
    expect(text).toContain('2')

    view.unmount()
  })

  it('applies year, month and employee filters', async () => {
    const view = renderPage()
    await settle()

    setInput(view.container, 'monthly-year', '2025')
    setSelect(view.container, 'monthly-month', '12')
    setSelect(view.container, 'monthly-employee', '11')
    await settle()

    expect(apiMocks.getMonthlySummary).toHaveBeenLastCalledWith(
      { year: 2025, month: 12, employeeId: 11 },
      expect.any(AbortSignal),
    )
    view.unmount()
  })

  it('surfaces safe validation and session errors', async () => {
    apiMocks.getMonthlySummary.mockRejectedValueOnce(
      new AttendanceApiError(400, 'Invalid year or month.'),
    )
    const invalid = renderPage()
    await settle()
    expect(pageText(invalid.container)).toContain('Invalid year or month.')
    invalid.unmount()

    apiMocks.getMonthlySummary.mockRejectedValueOnce(
      new AttendanceApiError(401, 'Your organization session is not active. Please sign in again.'),
    )
    const unauthorized = renderPage()
    await settle()
    expect(pageText(unauthorized.container)).toContain('Sign in page')
    unauthorized.unmount()
  })
})
