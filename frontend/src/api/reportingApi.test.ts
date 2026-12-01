import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './reportingApi'
import { ReportingApiError } from './reportingApi'

const fetchMock = vi.fn()

function jsonResponse(payload: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers(headers),
    json: async () => payload,
    blob: async () => new Blob([payload as BlobPart]),
  } as unknown as Response
}

function page<T>(content: T[]) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1, first: true, last: true }
}

const employeeRow = { id: 1, employeeCode: 'EMP-1', fullName: 'Ada Lovelace', workEmail: 'ada@example.com', department: 'Engineering', designation: 'Engineer', employmentStatus: 'ACTIVE', joiningDate: '2026-01-01' } as const
const attendanceSummary = { fromDate: '2026-01-01', toDate: '2026-01-31', totalRecords: 10, PRESENT: 8, ABSENT: 1, LATE: 1, HALF_DAY: 0, INCOMPLETE: 0, ON_LEAVE: 0, HOLIDAY: 0, WEEK_OFF: 0, attendancePercentage: 80, statusFilter: null, unfilteredTotalRecords: 10, chargeableDays: 10, presentEquivalentDays: 9, derivedAbsentDays: 1 }
const dailyAttendanceRow = { workDate: '2026-01-02', employeeCode: 'EMP-1', fullName: 'Ada Lovelace', status: 'PRESENT', workedMinutes: 480, lateMinutes: 0, breakMinutes: 60, calculationPolicy: 'STANDARD' } as const
const monthly = { year: 2026, month: 1, employeeId: null, totalDays: 20, statusCounts: { PRESENT: 18 }, presentDays: 18, lateDays: 1, incompleteDays: 0 }
const payrollSummary = { year: 2026, month: 1, periodStatus: 'FINALIZED', draftPeriod: false, employeeCount: 1, grossTotal: '1000.00', deductionsTotal: '100.00', netTotal: '900.00', statusCounts: { FINALIZED: 1, PAID: 0 } }
const payrollRecord = { employeeCode: 'EMP-1', employeeName: 'Ada Lovelace', status: 'FINALIZED', grossAmount: '1000.00', totalDeductions: '100.00', netAmount: '900.00', currency: 'USD', payrollPeriodStatus: 'FINALIZED' } as const
const payrollComponent = { type: 'EARNING', name: 'Basic', amount: '1000.00', count: 1 } as const
const payrollHistory = { year: 2026, month: 1, status: 'PAID', employeeCount: 1, netTotal: '900.00' } as const

async function expectApiError(op: Promise<unknown>, status: number | null, message: string) {
  let err: unknown
  try { await op } catch (e) { err = e }
  expect(err).toBeInstanceOf(ReportingApiError)
  expect((err as ReportingApiError).status).toBe(status)
  expect((err as ReportingApiError).message).toBe(message)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

describe('reportingApi', () => {
  it('requests report endpoints with credentials and params', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ totalEmployees: 2, activeEmployees: 1, inactiveEmployees: 1 }))
      .mockResolvedValueOnce(jsonResponse([{ department: 'Engineering', total: 2, active: 1, inactive: 1 }]))
      .mockResolvedValueOnce(jsonResponse(page([employeeRow])))
      .mockResolvedValueOnce(jsonResponse(attendanceSummary))
      .mockResolvedValueOnce(jsonResponse(page([dailyAttendanceRow])))
      .mockResolvedValueOnce(jsonResponse(monthly))
      .mockResolvedValueOnce(jsonResponse(payrollSummary))
      .mockResolvedValueOnce(jsonResponse(page([payrollRecord])))
      .mockResolvedValueOnce(jsonResponse([payrollComponent]))
      .mockResolvedValueOnce(jsonResponse(page([payrollHistory])))

    await api.getEmployeeSummary()
    await api.getEmployeeDepartmentReport()
    await api.listEmployeeReport({ search: 'Ada', status: 'ACTIVE', department: 'Eng', fromDate: '2026-01-01', toDate: '2026-01-31', page: 1, size: 10 })
    await api.getAttendanceSummary({ fromDate: '2026-01-01', toDate: '2026-01-31', employeeId: 7, status: 'PRESENT' })
    await api.listDailyAttendanceReport({ fromDate: '2026-01-01', toDate: '2026-01-31', employeeId: 7, status: 'PRESENT', page: 0, size: 20 })
    await api.getMonthlyAttendanceReport({ year: 2026, month: 1, employeeId: 7 })
    await api.getPayrollSummary({ year: 2026, month: 1 })
    await api.listPayrollRecordReport({ year: 2026, month: 1, page: 0, size: 20 })
    await api.listPayrollComponentReport({ year: 2026, month: 1 })
    await api.listPayrollHistoryReport({ fromYear: 2025, fromMonth: 1, toYear: 2026, toMonth: 1, page: 0, size: 20 })

    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual([
      '/api/v1/organizations/reports/employees/summary',
      '/api/v1/organizations/reports/employees/departments',
      '/api/v1/organizations/reports/employees?search=Ada&status=ACTIVE&department=Eng&fromDate=2026-01-01&toDate=2026-01-31&page=1&size=10',
      '/api/v1/organizations/reports/attendance/summary?fromDate=2026-01-01&toDate=2026-01-31&employeeId=7&status=PRESENT',
      '/api/v1/organizations/reports/attendance/daily?fromDate=2026-01-01&toDate=2026-01-31&employeeId=7&status=PRESENT&page=0&size=20',
      '/api/v1/organizations/reports/attendance/monthly?year=2026&month=1&employeeId=7',
      '/api/v1/organizations/reports/payroll/summary?year=2026&month=1',
      '/api/v1/organizations/reports/payroll/records?year=2026&month=1&page=0&size=20',
      '/api/v1/organizations/reports/payroll/components?year=2026&month=1',
      '/api/v1/organizations/reports/payroll/history?fromYear=2025&fromMonth=1&toYear=2026&toMonth=1&page=0&size=20',
    ])
    for (const call of fetchMock.mock.calls) {
      expect(call[1]).toEqual(expect.objectContaining({ method: 'GET', credentials: 'include' }))
    }
  })

  it('maps errors to safe messages and rejects malformed payloads', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: 'secret' }, 401))
      .mockResolvedValueOnce(jsonResponse({ error: 'secret' }, 403))
      .mockResolvedValueOnce(jsonResponse({ error: 'Invalid date range.' }, 400))
      .mockResolvedValueOnce(jsonResponse({ error: 'db host=secret' }, 400))
      .mockResolvedValueOnce(jsonResponse({ bad: true }))

    await expectApiError(api.getEmployeeSummary(), 401, 'Your organization session is not active. Please sign in again.')
    await expectApiError(api.getEmployeeSummary(), 403, 'This account is not authorized for the organization workspace.')
    await expectApiError(api.getEmployeeSummary(), 400, 'Invalid date range.')
    await expectApiError(api.getEmployeeSummary(), 400, 'Unable to load reporting information. Please try again.')
    await expectApiError(api.getEmployeeSummary(), 200, 'Unable to load reporting information. Please try again.')
  })

  it('validates the extended attendance summary and draft-period payroll summary', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({
        ...attendanceSummary,
        statusFilter: 'PRESENT',
        totalRecords: 8,
        unfilteredTotalRecords: 10,
        chargeableDays: 10,
        presentEquivalentDays: 9,
        derivedAbsentDays: 1,
      }))
      .mockResolvedValueOnce(jsonResponse({
        ...payrollSummary,
        periodStatus: 'DRAFT',
        draftPeriod: true,
        statusCounts: { FINALIZED: 0, PAID: 0 },
      }))
      .mockResolvedValueOnce(jsonResponse({ ...attendanceSummary, statusFilter: undefined, unfilteredTotalRecords: undefined }))
      .mockResolvedValueOnce(jsonResponse({ ...payrollSummary, draftPeriod: undefined }))

    const attendance = await api.getAttendanceSummary({})
    expect(attendance.statusFilter).toBe('PRESENT')
    expect(attendance.unfilteredTotalRecords).toBe(10)
    expect(attendance.chargeableDays).toBe(10)
    expect(attendance.presentEquivalentDays).toBe(9)
    expect(attendance.derivedAbsentDays).toBe(1)

    const payroll = await api.getPayrollSummary({ year: 2026, month: 1 })
    expect(payroll.draftPeriod).toBe(true)
    expect(payroll.statusCounts).toEqual({ FINALIZED: 0, PAID: 0 })

    await expectApiError(api.getAttendanceSummary({}), 200, 'Unable to load reporting information. Please try again.')
    await expectApiError(api.getPayrollSummary({ year: 2026, month: 1 }), 200, 'Unable to load reporting information. Please try again.')
  })

  it('blocks invalid dates, employee IDs and payroll periods before fetch', async () => {
    await expectApiError(
      api.listEmployeeReport({ fromDate: '2026-02-01', toDate: '2026-01-01', page: 0, size: 20 }),
      400,
      'From date must not be after to date.',
    )
    await expectApiError(
      api.getAttendanceSummary({ fromDate: '2026-13-01' }),
      400,
      'Invalid date range.',
    )
    await expectApiError(
      api.listDailyAttendanceReport({ employeeId: 0, page: 0, size: 20 }),
      400,
      'Invalid request.',
    )
    await expectApiError(
      api.getMonthlyAttendanceReport({ year: 2026, month: 13 }),
      400,
      'Invalid year or month.',
    )
    await expectApiError(
      api.getPayrollSummary({ year: NaN, month: 1 }),
      400,
      'Invalid year or month.',
    )
    await expectApiError(
      api.listPayrollRecordReport({ year: 2026, month: 0, page: 0, size: 20 }),
      400,
      'Invalid year or month.',
    )
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('refuses to export invalid payroll periods and drops NaN query values', async () => {
    await expectApiError(
      api.exportReport('payroll', { year: NaN, month: 1 }),
      400,
      'Invalid year or month.',
    )
    await expectApiError(
      api.exportReport('payroll', { year: 2026, month: 13 }),
      400,
      'Invalid year or month.',
    )
    await expectApiError(
      api.exportReport('payroll', { year: 2026 }),
      400,
      'Invalid year or month.',
    )
    expect(fetchMock).not.toHaveBeenCalled()

    const blob = new Blob(['xlsx'], { type: 'application/octet-stream' })
    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': blob.type }),
      blob: async () => blob,
      json: async () => ({}),
    } as unknown as Response)
    await api.exportReport('attendance', { employeeId: NaN, status: 'PRESENT' })
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/organizations/reports/exports/attendance.xlsx?status=PRESENT',
      expect.objectContaining({ method: 'GET', credentials: 'include' }),
    )
    expect(fetchMock.mock.calls[0][0]).not.toContain('NaN')
  })

  it('exports blob with safe filename and validates content type', async () => {
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': blob.type }),
      blob: async () => blob,
      json: async () => ({}),
    } as unknown as Response)

    const result = await api.exportReport('payroll', { year: 2026, month: 1 })
    expect(result.filename).toBe('salaryai-payroll-report-2026-01.xlsx')
    expect(result.blob.size).toBeGreaterThan(0)

    fetchMock.mockResolvedValueOnce({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': 'text/html' }),
      blob: async () => new Blob(['bad'], { type: 'text/html' }),
      json: async () => ({}),
    } as unknown as Response)
    await expectApiError(api.exportReport('employees', {}), 200, 'Unable to export the report. Please try again.')
  })

  it('surfaces the safe export-too-large message', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(
      { error: 'Report result is too large. Narrow the filters and retry.' },
      400,
    ))
    await expectApiError(
      api.exportReport('employees', {}),
      400,
      'Report result is too large. Narrow the filters and retry.',
    )
  })
})
