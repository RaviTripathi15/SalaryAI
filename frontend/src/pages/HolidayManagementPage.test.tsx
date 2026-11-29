import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import HolidayManagementPage from './HolidayManagementPage'
import { attendancePage, sampleHoliday } from '../test/attendanceTestUtils'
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
  listHolidays: vi.fn(),
  createHoliday: vi.fn(),
  updateHoliday: vi.fn(),
  deleteHoliday: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return {
    ...actual,
    listHolidays: apiMocks.listHolidays,
    createHoliday: apiMocks.createHoliday,
    updateHoliday: apiMocks.updateHoliday,
    deleteHoliday: apiMocks.deleteHoliday,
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

function renderPage() {
  return renderEmployeeRoute(
    <HolidayManagementPage />,
    '/organization/attendance/holidays',
    '/organization/attendance/holidays',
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
  apiMocks.listHolidays.mockResolvedValue(attendancePage([sampleHoliday]))
  apiMocks.createHoliday.mockResolvedValue({ ...sampleHoliday, id: 30 })
  apiMocks.updateHoliday.mockResolvedValue(sampleHoliday)
  apiMocks.deleteHoliday.mockResolvedValue(undefined)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('HolidayManagementPage', () => {
  it('shows a loading state while holidays are pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listHolidays.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading holidays...')
    view.unmount()
    pending.resolve(attendancePage([sampleHoliday]))
  })

  it('renders holidays from the backend page', async () => {
    const view = renderPage()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Republic Day')
    expect(text).toContain('2026-01-26')
    expect(text).toContain('India')
    view.unmount()
  })

  it('creates a holiday with normalized optional fields', async () => {
    const view = renderPage()
    await settle()

    setInput(view.container, 'holiday-name', '  Independence Day  ')
    setInput(view.container, 'holiday-date', '2026-08-15')
    setInput(view.container, 'holiday-calendar', '  India  ')
    setInput(view.container, 'holiday-description', '  National holiday  ')
    submitForm(view.container)
    await settle()

    expect(apiMocks.createHoliday).toHaveBeenCalledWith({
      name: 'Independence Day',
      holidayDate: '2026-08-15',
      description: 'National holiday',
      calendarName: 'India',
      version: null,
    })
    expect(pageText(view.container)).toContain('Holiday created successfully.')
    view.unmount()
  })

  it('confirms before deleting a holiday', async () => {
    const view = renderPage()
    await settle()

    click(view.container, 'table tbody tr:first-child .employee-danger-button')
    expect(pageText(view.container)).toContain('Delete holiday')
    expect(apiMocks.deleteHoliday).not.toHaveBeenCalled()

    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.deleteHoliday).toHaveBeenCalledWith(7, 1)
    expect(pageText(view.container)).toContain('Holiday deleted successfully.')
    view.unmount()
  })

  it('surfaces duplicate-date conflicts and payroll-safe errors', async () => {
    apiMocks.createHoliday.mockRejectedValueOnce(
      new AttendanceApiError(409, 'A holiday already exists on this date.'),
    )
    const view = renderPage()
    await settle()

    setInput(view.container, 'holiday-name', 'Duplicate')
    setInput(view.container, 'holiday-date', '2026-01-26')
    submitForm(view.container)
    await settle()

    expect(pageText(view.container)).toContain('A holiday already exists on this date.')
    view.unmount()
  })

  it('redirects on 401', async () => {
    apiMocks.listHolidays.mockRejectedValueOnce(
      new AttendanceApiError(401, 'Your organization session is not active. Please sign in again.'),
    )
    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Sign in page')
    view.unmount()
  })
})
