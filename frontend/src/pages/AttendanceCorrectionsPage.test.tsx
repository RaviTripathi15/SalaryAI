import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import AttendanceCorrectionsPage from './AttendanceCorrectionsPage'
import {
  attendanceEmployees,
  attendancePage,
  sampleAudit,
  sampleCorrection,
  sampleDaily,
} from '../test/attendanceTestUtils'
import {
  click,
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
  submitForm,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  listEmployees: vi.fn(),
  getDailyRecord: vi.fn(),
  createCorrection: vi.fn(),
  listCorrections: vi.fn(),
  listAuditRecords: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return {
    ...actual,
    getDailyRecord: apiMocks.getDailyRecord,
    createCorrection: apiMocks.createCorrection,
    listCorrections: apiMocks.listCorrections,
    listAuditRecords: apiMocks.listAuditRecords,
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
    <AttendanceCorrectionsPage />,
    '/organization/attendance/corrections',
    '/organization/attendance/corrections',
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
  apiMocks.getDailyRecord.mockResolvedValue(sampleDaily)
  apiMocks.createCorrection.mockResolvedValue(sampleCorrection)
  apiMocks.listCorrections.mockResolvedValue(attendancePage([sampleCorrection]))
  apiMocks.listAuditRecords.mockResolvedValue(attendancePage([sampleAudit]))
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('AttendanceCorrectionsPage', () => {
  it('shows a loading state while corrections are pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listCorrections.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading corrections...')
    view.unmount()
    pending.resolve(attendancePage([sampleCorrection]))
  })

  it('loads a daily record and populates the correction form', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'correction-lookup-employee', '11')
    setInput(view.container, 'correction-lookup-date', '2026-06-15')
    click(view.container, '.attendance-inline-action button')
    await settle()

    expect(apiMocks.getDailyRecord).toHaveBeenCalledWith(11, '2026-06-15')
    expect(
      (view.container.querySelector('#correction-daily-id') as HTMLInputElement).value,
    ).toBe('12')
    expect(
      (view.container.querySelector('#correction-version') as HTMLInputElement).value,
    ).toBe('2')
    expect(pageText(view.container)).toContain('Present')

    view.unmount()
  })

  it('applies a correction with expected version and reason', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'correction-lookup-employee', '11')
    setInput(view.container, 'correction-lookup-date', '2026-06-15')
    click(view.container, '.attendance-inline-action button')
    await settle()

    setInput(view.container, 'correction-check-in', '2026-06-15T14:30')
    setInput(view.container, 'correction-reason', '  Payroll review  ')
    submitForm(view.container)
    await settle()

    expect(apiMocks.createCorrection).toHaveBeenCalledWith(
      expect.objectContaining({
        dailyAttendanceId: 12,
        expectedVersion: 2,
        reason: 'Payroll review',
        correctedStatus: 'PRESENT',
        correctedCheckIn: '2026-06-15T14:30:00.000Z',
      }),
    )
    expect(pageText(view.container)).toContain('Correction applied successfully.')
    expect((view.container.querySelector('#correction-daily-id') as HTMLInputElement).value).toBe('')
    expect((view.container.querySelector('#correction-reason') as HTMLTextAreaElement).value).toBe('')
    view.unmount()
  })

  it('surfaces payroll lock and not-found errors safely', async () => {
    apiMocks.createCorrection.mockRejectedValueOnce(
      new AttendanceApiError(409, 'Attendance for this work date is payroll locked.'),
    )
    const locked = renderPage()
    await settle()

    setInput(locked.container, 'correction-daily-id', '12')
    setInput(locked.container, 'correction-version', '2')
    setInput(locked.container, 'correction-reason', 'Late correction')
    submitForm(locked.container)
    await settle()
    expect(pageText(locked.container)).toContain(
      'Attendance for this work date is payroll locked.',
    )
    locked.unmount()

    apiMocks.getDailyRecord.mockRejectedValueOnce(
      new AttendanceApiError(404, 'Attendance record not found.'),
    )
    const missing = renderPage()
    await settle()
    setSelect(missing.container, 'correction-lookup-employee', '11')
    click(missing.container, '.attendance-inline-action button')
    await settle()
    expect(pageText(missing.container)).toContain('Attendance record not found.')
    missing.unmount()
  })

  it('renders correction history and audit trail', async () => {
    const view = renderPage()
    await settle()

    expect(view.container.querySelector('#corrections-filter-employee')).toBeNull()
    const text = pageText(view.container)
    expect(text).toContain('Missed punch')
    expect(text).toContain('CHECK IN')
    expect(text).toContain('admin@example.com')

    view.unmount()
  })

  it('redirects on 401 and hides backend details', async () => {
    apiMocks.listAuditRecords.mockRejectedValueOnce(new AttendanceApiError(401, 'secret'))
    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Sign in page')
    expect(pageText(view.container)).not.toContain('secret')
    view.unmount()
  })
})
