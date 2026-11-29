import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import AttendanceDashboardPage from './AttendanceDashboardPage'
import {
  attendancePage,
  sampleAudit,
  sampleDaily,
  sampleSettings,
  sampleStatusCounts,
} from '../test/attendanceTestUtils'
import {
  click,
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  settle,
  submitForm,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  getAttendanceSettings: vi.fn(),
  getDailyStatusCounts: vi.fn(),
  getDailyOverview: vi.fn(),
  listAuditRecords: vi.fn(),
  updateAttendanceSettings: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )

  return {
    ...actual,
    getAttendanceSettings: apiMocks.getAttendanceSettings,
    getDailyStatusCounts: apiMocks.getDailyStatusCounts,
    getDailyOverview: apiMocks.getDailyOverview,
    listAuditRecords: apiMocks.listAuditRecords,
    updateAttendanceSettings: apiMocks.updateAttendanceSettings,
  }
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

function renderDashboard() {
  return renderEmployeeRoute(
    <AttendanceDashboardPage />,
    '/organization/attendance',
    '/organization/attendance',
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
  apiMocks.getAttendanceSettings.mockResolvedValue(sampleSettings)
  apiMocks.getDailyStatusCounts.mockResolvedValue(sampleStatusCounts)
  apiMocks.getDailyOverview.mockResolvedValue(attendancePage([sampleDaily]))
  apiMocks.listAuditRecords.mockResolvedValue(attendancePage([sampleAudit]))
  apiMocks.updateAttendanceSettings.mockResolvedValue({
    ...sampleSettings,
    timeZoneId: 'UTC',
    version: 4,
  })
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('AttendanceDashboardPage', () => {
  it('shows a loading state while the overview is pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.getDailyOverview.mockReturnValueOnce(pending.promise)

    const view = renderDashboard()
    await settle()

    expect(pageText(view.container)).toContain('Loading attendance overview...')
    view.unmount()
    pending.resolve(attendancePage([sampleDaily]))
  })

  it('renders counts, records, audit activity and settings', async () => {
    const view = renderDashboard()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Attendance overview')
    expect(text).toContain('Ada Lovelace')
    expect(text).toContain('Present')
    expect(text).toContain('4')
    expect(text).toContain('CHECK IN')
    expect((view.container.querySelector('#settings-timezone') as HTMLInputElement).value).toBe(
      'Asia/Kolkata',
    )
    expect((view.container.querySelector('#settings-policy') as HTMLSelectElement).value).toBe(
      'STANDARD',
    )

    view.unmount()
  })

  it('saves settings with the current version and shows success', async () => {
    const view = renderDashboard()
    await settle()

    setInput(view.container, 'settings-timezone', '  UTC  ')
    setInput(view.container, 'settings-grace', '10')
    submitForm(view.container)
    await settle()

    expect(apiMocks.updateAttendanceSettings).toHaveBeenCalledWith({
      timeZoneId: 'UTC',
      gracePeriodMinutes: 10,
      calculationPolicy: 'STANDARD',
      defaultStartTime: '09:00:00',
      defaultEndTime: '18:00:00',
      defaultBreakMinutes: 60,
      defaultWorkingDays: 'MON,TUE,WED,THU,FRI',
      payrollLockThrough: null,
      version: 3,
    })
    expect(pageText(view.container)).toContain('Attendance settings saved successfully.')

    view.unmount()
  })

  it('validates settings locally before calling the API', async () => {
    const view = renderDashboard()
    await settle()

    setInput(view.container, 'settings-timezone', '')
    submitForm(view.container)
    await settle()

    expect(apiMocks.updateAttendanceSettings).not.toHaveBeenCalled()
    expect(pageText(view.container)).toContain('Time zone is required.')
    view.unmount()
  })

  it('redirects on 401 and shows a safe forbidden error on 403', async () => {
    apiMocks.getDailyOverview.mockRejectedValueOnce(
      new AttendanceApiError(401, 'Your organization session is not active. Please sign in again.'),
    )
    const unauthorized = renderDashboard()
    await settle()
    expect(pageText(unauthorized.container)).toContain('Sign in page')
    unauthorized.unmount()

    apiMocks.getDailyOverview.mockRejectedValueOnce(
      new AttendanceApiError(403, 'This account is not authorized for the organization workspace.'),
    )
    apiMocks.getCurrentOrganization.mockResolvedValueOnce({
      id: 7,
      name: 'Acme',
      email: 'acme@example.com',
      role: 'ORGANIZATION_ADMIN',
    })
    const forbidden = renderDashboard()
    await settle()
    expect(pageText(forbidden.container)).toContain(
      'This account is not authorized for the organization workspace.',
    )
    expect(pageText(forbidden.container)).not.toContain('/api/v1')
    forbidden.unmount()
  })

  it('surfaces a safe payroll lock conflict when saving settings', async () => {
    apiMocks.updateAttendanceSettings.mockRejectedValueOnce(
      new AttendanceApiError(409, 'Attendance for this work date is payroll locked.'),
    )
    const view = renderDashboard()
    await settle()

    click(view.container, '.attendance-form-actions button')
    await settle()

    expect(pageText(view.container)).toContain(
      'Attendance for this work date is payroll locked.',
    )
    view.unmount()
  })
})
