import { act } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ReportingApiError } from '../api/reportingApi'
import {
  ReportingDashboardPage,
  EmployeeReportPage,
  AttendanceReportPage,
  PayrollReportPage,
} from './ReportingPages'
import {
  advanceDebounce,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  getEmployeeSummary: vi.fn(),
  getEmployeeDepartmentReport: vi.fn(),
  listEmployeeReport: vi.fn(),
  getAttendanceSummary: vi.fn(),
  listDailyAttendanceReport: vi.fn(),
  getMonthlyAttendanceReport: vi.fn(),
  getPayrollSummary: vi.fn(),
  listPayrollRecordReport: vi.fn(),
  listPayrollComponentReport: vi.fn(),
  listPayrollHistoryReport: vi.fn(),
  downloadReportExport: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/reportingApi', async () => {
  const actual = await vi.importActual<typeof import('../api/reportingApi')>('../api/reportingApi')
  return {
    ...actual,
    getEmployeeSummary: apiMocks.getEmployeeSummary,
    getEmployeeDepartmentReport: apiMocks.getEmployeeDepartmentReport,
    listEmployeeReport: apiMocks.listEmployeeReport,
    getAttendanceSummary: apiMocks.getAttendanceSummary,
    listDailyAttendanceReport: apiMocks.listDailyAttendanceReport,
    getMonthlyAttendanceReport: apiMocks.getMonthlyAttendanceReport,
    getPayrollSummary: apiMocks.getPayrollSummary,
    listPayrollRecordReport: apiMocks.listPayrollRecordReport,
    listPayrollComponentReport: apiMocks.listPayrollComponentReport,
    listPayrollHistoryReport: apiMocks.listPayrollHistoryReport,
    downloadReportExport: apiMocks.downloadReportExport,
  }
})

vi.mock('../api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationApi')>('../api/organizationApi')
  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
    logoutOrganization: apiMocks.logoutOrganization,
  }
})

function renderPage(element: React.ReactElement, path: string) {
  return renderEmployeeRoute(element, path, path)
}

function clickButton(container: HTMLElement, label: string) {
  const button = Array.from(container.querySelectorAll('button')).find((b) => b.textContent?.trim() === label)
  if (!button) throw new Error(`Button ${label} not found`)
  act(() => { button.click() })
}

const employeePage = (content: any[] = []) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1, first: true, last: true })

beforeEach(() => {
  vi.clearAllMocks()
  apiMocks.getCurrentOrganization.mockResolvedValue({ id: 7, name: 'Acme', email: 'admin@example.com', role: 'ORGANIZATION_ADMIN' })
  apiMocks.logoutOrganization.mockResolvedValue(undefined)
  apiMocks.getEmployeeSummary.mockResolvedValue({ totalEmployees: 2, activeEmployees: 1, inactiveEmployees: 1 })
  apiMocks.getEmployeeDepartmentReport.mockResolvedValue([{ department: 'Engineering', total: 2, active: 1, inactive: 1 }])
  apiMocks.listEmployeeReport.mockResolvedValue(employeePage([{ id: 1, employeeCode: 'EMP-1', fullName: 'Ada Lovelace', workEmail: 'ada@example.com', department: 'Engineering', designation: 'Engineer', employmentStatus: 'ACTIVE', joiningDate: '2026-01-01' }]))
  apiMocks.getAttendanceSummary.mockResolvedValue({ fromDate: '2026-01-01', toDate: '2026-01-31', totalRecords: 10, PRESENT: 8, ABSENT: 1, LATE: 1, HALF_DAY: 0, INCOMPLETE: 0, ON_LEAVE: 0, HOLIDAY: 0, WEEK_OFF: 0, attendancePercentage: null, statusFilter: null, unfilteredTotalRecords: 10, chargeableDays: 10, presentEquivalentDays: 9, derivedAbsentDays: 1 })
  apiMocks.listDailyAttendanceReport.mockResolvedValue(employeePage([{ workDate: '2026-01-02', employeeCode: 'EMP-1', fullName: 'Ada Lovelace', status: 'PRESENT', workedMinutes: 480, lateMinutes: 0, breakMinutes: 60, calculationPolicy: 'STANDARD' }]))
  apiMocks.getMonthlyAttendanceReport.mockResolvedValue({ year: 2026, month: 1, employeeId: null, totalDays: 20, statusCounts: { PRESENT: 18 }, presentDays: 18, lateDays: 1, incompleteDays: 0 })
  apiMocks.getPayrollSummary.mockResolvedValue({ year: 2026, month: 1, periodStatus: 'FINALIZED', draftPeriod: false, employeeCount: 1, grossTotal: '1000.00', deductionsTotal: '100.00', netTotal: '900.00', statusCounts: { FINALIZED: 1, PAID: 0 } })
  apiMocks.listPayrollRecordReport.mockResolvedValue(employeePage([{ employeeCode: 'EMP-1', employeeName: 'Ada Lovelace', status: 'PAID', grossAmount: '1000.00', totalDeductions: '100.00', netAmount: '900.00', currency: 'USD', payrollPeriodStatus: 'FINALIZED' }]))
  apiMocks.listPayrollComponentReport.mockResolvedValue([{ type: 'EARNING', name: 'Basic', amount: '1000.00', count: 1 }])
  apiMocks.listPayrollHistoryReport.mockResolvedValue(employeePage([{ year: 2026, month: 1, status: 'PAID', employeeCount: 1, netTotal: '900.00' }]))
  apiMocks.downloadReportExport.mockResolvedValue(undefined)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('ReportingDashboardPage', () => {
  it('renders report category links', async () => {
    const view = renderPage(<ReportingDashboardPage />, '/organization/reports')
    await settle()
    const text = pageText(view.container)
    expect(text).toContain('Employee reports')
    expect(text).toContain('Attendance reports')
    expect(text).toContain('Payroll reports')
    expect(view.container.querySelector('a[href="/organization/reports/employees"]')).not.toBeNull()
    view.unmount()
  })
})

describe('EmployeeReportPage', () => {
  it('loads, filters, paginates and exports', async () => {
    const view = renderPage(<EmployeeReportPage />, '/organization/reports/employees')
    await settle()
    expect(pageText(view.container)).toContain('Ada Lovelace')
    setInput(view.container, 'employee-report-search', 'Ada')
    await advanceDebounce()
    await settle()
    expect(apiMocks.listEmployeeReport).toHaveBeenLastCalledWith(expect.objectContaining({ search: 'Ada' }), expect.any(AbortSignal))

    setSelect(view.container, 'employee-report-size', '10')
    await settle()
    expect(apiMocks.listEmployeeReport).toHaveBeenLastCalledWith(expect.objectContaining({ size: 10, page: 0 }), expect.any(AbortSignal))

    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).toHaveBeenCalledWith('employees', expect.any(Object))
    view.unmount()
  })

  it('handles 401 and 403 safely', async () => {
    apiMocks.listEmployeeReport.mockRejectedValueOnce(new ReportingApiError(401, 'secret'))
    const view = renderPage(<EmployeeReportPage />, '/organization/reports/employees')
    await settle()
    expect(pageText(view.container)).toContain('Sign in page')
    view.unmount()

    apiMocks.listEmployeeReport.mockReset()
    apiMocks.listEmployeeReport.mockRejectedValue(new ReportingApiError(403, 'secret'))
    const view2 = renderPage(<EmployeeReportPage />, '/organization/reports/employees')
    await settle()
    expect(pageText(view2.container)).toContain('not authorized')
    view2.unmount()
  })

  it('blocks loads and exports for an invalid date range', async () => {
    const view = renderPage(<EmployeeReportPage />, '/organization/reports/employees')
    await settle()
    setInput(view.container, 'employee-report-from', '2026-02-01')
    setInput(view.container, 'employee-report-to', '2026-01-01')
    vi.clearAllMocks()
    await settle()

    expect(pageText(view.container)).toContain('From date must not be after to date.')
    expect(apiMocks.getEmployeeSummary).not.toHaveBeenCalled()
    expect(apiMocks.getEmployeeDepartmentReport).not.toHaveBeenCalled()
    expect(apiMocks.listEmployeeReport).not.toHaveBeenCalled()
    const exportButton = Array.from(view.container.querySelectorAll('button'))
      .find((b) => b.textContent?.trim() === 'Export XLSX')
    expect(exportButton?.disabled).toBe(true)
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).not.toHaveBeenCalled()

    setInput(view.container, 'employee-report-to', '2026-02-05')
    await settle()
    expect(apiMocks.listEmployeeReport).toHaveBeenCalled()
    expect(exportButton?.disabled).toBe(false)
    view.unmount()
  })
})

describe('AttendanceReportPage', () => {
  it('shows no records for null percentage and supports export', async () => {
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    expect(pageText(view.container)).toContain('No records')
    expect(pageText(view.container)).not.toContain('0.00%')
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).toHaveBeenCalledWith('attendance', expect.any(Object))
    view.unmount()
  })

  it('shows safe 403 message', async () => {
    apiMocks.getAttendanceSummary.mockRejectedValueOnce(new ReportingApiError(403, 'secret'))
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    expect(pageText(view.container)).toContain('not authorized')
    view.unmount()
  })

  it('blocks all attendance requests for an invalid employee ID', async () => {
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    setInput(view.container, 'attendance-report-employee', 'abc')
    vi.clearAllMocks()
    await settle()

    expect(pageText(view.container)).toContain('Employee ID must be a positive number.')
    expect(apiMocks.getAttendanceSummary).not.toHaveBeenCalled()
    expect(apiMocks.listDailyAttendanceReport).not.toHaveBeenCalled()
    expect(apiMocks.getMonthlyAttendanceReport).not.toHaveBeenCalled()
    const exportButton = Array.from(view.container.querySelectorAll('button'))
      .find((b) => b.textContent?.trim() === 'Export XLSX')
    expect(exportButton?.disabled).toBe(true)
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).not.toHaveBeenCalled()

    setInput(view.container, 'attendance-report-employee', '7')
    await settle()
    expect(apiMocks.listDailyAttendanceReport).toHaveBeenCalledWith(
      expect.objectContaining({ employeeId: 7 }),
      expect.any(AbortSignal),
    )
    expect(exportButton?.disabled).toBe(false)
    view.unmount()
  })

  it('blocks all attendance requests for an invalid monthly period', async () => {
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    setInput(view.container, 'attendance-report-month', '13')
    vi.clearAllMocks()
    await settle()

    expect(pageText(view.container)).toContain('Year and month are required.')
    expect(apiMocks.getAttendanceSummary).not.toHaveBeenCalled()
    expect(apiMocks.listDailyAttendanceReport).not.toHaveBeenCalled()
    expect(apiMocks.getMonthlyAttendanceReport).not.toHaveBeenCalled()
    expect(apiMocks.downloadReportExport).not.toHaveBeenCalled()
    view.unmount()
  })

  it('shows the loading label while a valid report is loading', async () => {
    apiMocks.getAttendanceSummary.mockImplementation(() => new Promise(() => {}))
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    expect(pageText(view.container)).toContain('Loading attendance report...')
    view.unmount()
  })

  it('explains displayed counts and the unfiltered percentage basis', async () => {
    apiMocks.getAttendanceSummary.mockResolvedValue({
      fromDate: '2026-01-01', toDate: '2026-01-31', totalRecords: 8,
      PRESENT: 8, ABSENT: 1, LATE: 1, HALF_DAY: 0, INCOMPLETE: 0,
      ON_LEAVE: 0, HOLIDAY: 0, WEEK_OFF: 0, attendancePercentage: 85,
      statusFilter: 'PRESENT', unfilteredTotalRecords: 10,
      chargeableDays: 10, presentEquivalentDays: 9, derivedAbsentDays: 1,
    })
    const view = renderPage(<AttendanceReportPage />, '/organization/reports/attendance')
    await settle()
    const text = pageText(view.container)
    expect(text).toContain('Displayed records')
    expect(text).toContain('Showing 8 displayed records for Present of 10 total records.')
    expect(text).toContain('Attendance % (unfiltered)')
    expect(text).toContain('uses all 10 unfiltered records over 10 chargeable days')
    expect(text).toContain('1 of the chargeable days are derived absences')
    view.unmount()
  })
})

describe('PayrollReportPage', () => {
  it('labels PAID as marked paid outside system and exports', async () => {
    const view = renderPage(<PayrollReportPage />, '/organization/reports/payroll')
    await settle()
    const text = pageText(view.container)
    expect(text).toContain('Marked paid outside system')
    expect(text).not.toContain('bank transfer')
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).toHaveBeenCalledWith('payroll', expect.any(Object))
    view.unmount()
  })

  it('shows draft period state instead of a Draft record count', async () => {
    apiMocks.getPayrollSummary.mockResolvedValue({
      year: 2026, month: 1, periodStatus: 'DRAFT', draftPeriod: true,
      employeeCount: 2, grossTotal: '0', deductionsTotal: '0', netTotal: '0',
      statusCounts: { FINALIZED: 0, PAID: 0 },
    })
    const view = renderPage(<PayrollReportPage />, '/organization/reports/payroll')
    await settle()
    const text = pageText(view.container)
    expect(text).toContain('Draft period')
    expect(text).toContain('Yes')
    expect(text).not.toContain('bank transfer')
    const metricLabels = Array.from(view.container.querySelectorAll('.attendance-metric span'))
      .map((element) => element.textContent?.trim())
    expect(metricLabels).not.toContain('Draft')
    expect(metricLabels).toContain('Finalized records')
    expect(metricLabels).toContain('Marked paid records')
    view.unmount()
  })

  it('redirects on 401', async () => {
    apiMocks.getPayrollSummary.mockRejectedValueOnce(new ReportingApiError(401, 'secret'))
    const view = renderPage(<PayrollReportPage />, '/organization/reports/payroll')
    await settle()
    expect(pageText(view.container)).toContain('Sign in page')
    view.unmount()
  })

  it('blocks loads and exports for an invalid payroll period', async () => {
    const view = renderPage(<PayrollReportPage />, '/organization/reports/payroll')
    await settle()
    setInput(view.container, 'payroll-report-year', '0')
    vi.clearAllMocks()
    await settle()

    expect(pageText(view.container)).toContain('Year and month are required.')
    expect(apiMocks.getPayrollSummary).not.toHaveBeenCalled()
    expect(apiMocks.listPayrollRecordReport).not.toHaveBeenCalled()
    expect(apiMocks.listPayrollComponentReport).not.toHaveBeenCalled()
    const exportButton = Array.from(view.container.querySelectorAll('button'))
      .find((b) => b.textContent?.trim() === 'Export XLSX')
    expect(exportButton?.disabled).toBe(true)
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).not.toHaveBeenCalled()

    setInput(view.container, 'payroll-report-year', '2026')
    setInput(view.container, 'payroll-report-month', '2')
    await settle()
    expect(apiMocks.getPayrollSummary).toHaveBeenCalledWith(
      { year: 2026, month: 2 },
      expect.any(AbortSignal),
    )
    expect(exportButton?.disabled).toBe(false)
    clickButton(view.container, 'Export XLSX')
    await settle()
    expect(apiMocks.downloadReportExport).toHaveBeenCalledWith('payroll', { year: 2026, month: 2 })
    view.unmount()
  })
})
