import { useCallback, useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceField,
  AttendancePagination,
  AttendancePanel,
  AttendanceState,
} from '../components/AttendanceUi'
import { useReportingLoader } from '../hooks/useReportingLoader'
import * as reportingApi from '../api/reportingApi'
import type {
  AttendanceSummaryReport,
  DailyAttendanceReportRow,
  DepartmentEmployeeReport,
  EmployeeReportRow,
  EmployeeSummaryReport,
  MonthlyAttendanceReport,
  PayrollComponentReportRow,
  PayrollHistoryReportRow,
  PayrollRecordReportRow,
  PayrollSummaryReport,
  ReportAttendanceStatus,
  ReportEmployeeStatus,
} from '../api/reportingApi'
import {
  formatMonth,
  formatPercentage,
  formatReportDate,
  formatReportMoney,
  isValidDateRange,
  isValidIsoDate,
  isValidYearMonth,
  labelStatus,
} from '../utils/reportingUi'
import { reportingMutationMessage } from '../utils/reportingSession'
import { isAbortError } from '../utils/attendanceUi'

const DEFAULT_PAGE_SIZE = 20
const PAGE_SIZES = [10, 20, 50]

function useDebouncedValue<T>(value: T, delayMs: number): T {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delayMs)
    return () => window.clearTimeout(timer)
  }, [value, delayMs])
  return debounced
}

function statusBadgeClass(status: string): string {
  const normalized = status.toLowerCase()
  if (normalized === 'active' || normalized === 'present' || normalized === 'paid' || normalized === 'finalized') {
    return 'employee-badge employee-badge-active'
  }
  if (normalized === 'inactive' || normalized === 'late' || normalized === 'incomplete' || normalized === 'draft') {
    return 'employee-badge employee-badge-inactive'
  }
  if (normalized === 'absent') return 'employee-badge employee-badge-absent'
  return 'employee-badge'
}

function exportButtonLabel(isExporting: boolean): string {
  return isExporting ? 'Exporting...' : 'Export XLSX'
}

async function handleExport(
  type: reportingApi.ReportExportType,
  params: Record<string, string | number | null | undefined>,
  navigate: ReturnType<typeof useNavigate>,
  setError: (value: string) => void,
  setExporting: (value: boolean) => void,
): Promise<void> {
  setExporting(true)
  setError('')
  try {
    await reportingApi.downloadReportExport(type, params)
  } catch (error) {
    if (isAbortError(error)) return
    const message = await reportingMutationMessage(
      error,
      'Unable to export the report. Please try again.',
      () => navigate('/', { replace: true }),
    )
    if (message !== null) setError(message)
  } finally {
    setExporting(false)
  }
}

export function ReportingDashboardPage() {
  return (
    <EmployeeWorkspaceLayout
      title="Reports"
      subtitle="View employee, attendance, and payroll reports for your organization."
      eyebrow="REPORTING"
    >
      <div className="attendance-page-grid">
        <AttendancePanel
          title="Employee reports"
          description="Summary, department breakdown, and searchable employee records."
          actions={<Link className="employee-secondary-button" to="/organization/reports/employees">Open</Link>}
        >
          <p className="payroll-note">Track headcount, status, and department distribution.</p>
        </AttendancePanel>
        <AttendancePanel
          title="Attendance reports"
          description="Daily and monthly attendance summaries with filters and exports."
          actions={<Link className="employee-secondary-button" to="/organization/reports/attendance">Open</Link>}
        >
          <p className="payroll-note">Review attendance outcomes and percentage trends.</p>
        </AttendancePanel>
        <AttendancePanel
          title="Payroll reports"
          description="Period summaries, records, components, and history."
          actions={<Link className="employee-secondary-button" to="/organization/reports/payroll">Open</Link>}
        >
          <p className="payroll-note">Payroll paid status means marked paid outside system.</p>
        </AttendancePanel>
      </div>
    </EmployeeWorkspaceLayout>
  )
}

interface EmployeeReportData {
  summary: EmployeeSummaryReport
  departments: DepartmentEmployeeReport[]
  rows: reportingApi.PageResponse<EmployeeReportRow>
}

export function EmployeeReportPage() {
  const navigate = useNavigate()
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState<ReportEmployeeStatus | ''>('')
  const [department, setDepartment] = useState('')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(DEFAULT_PAGE_SIZE)
  const [exportError, setExportError] = useState('')
  const [isExporting, setIsExporting] = useState(false)
  const debouncedSearch = useDebouncedValue(search, 300)

  const dateError = (fromDate && !isValidIsoDate(fromDate)) || (toDate && !isValidIsoDate(toDate))
    ? 'Dates must use YYYY-MM-DD format.'
    : !isValidDateRange(fromDate, toDate)
      ? 'From date must not be after to date.'
      : ''

  const load = useCallback(async (signal: AbortSignal): Promise<EmployeeReportData> => {
    const [summary, departments, rows] = await Promise.all([
      reportingApi.getEmployeeSummary(signal),
      reportingApi.getEmployeeDepartmentReport(signal),
      reportingApi.listEmployeeReport(
        {
          search: debouncedSearch || undefined,
          status: status || undefined,
          department: department || undefined,
          fromDate: fromDate || undefined,
          toDate: toDate || undefined,
          page,
          size,
        },
        signal,
      ),
    ])
    return { summary, departments, rows }
  }, [debouncedSearch, status, department, fromDate, toDate, page, size])

  const hasInvalidFilter = Boolean(dateError)
  const { data, isLoading, error } = useReportingLoader(load, !hasInvalidFilter)

  return (
    <EmployeeWorkspaceLayout
      title="Employee reports"
      subtitle="Search and filter employee records, review department distribution, and export results."
      eyebrow="REPORTING"
    >
      <AttendancePanel
        title="Filters"
        actions={
          <button
            type="button"
            className="employee-secondary-button"
            disabled={isExporting || hasInvalidFilter}
            onClick={() => {
              if (hasInvalidFilter) return
              void handleExport('employees', {
                search: debouncedSearch || undefined, status: status || undefined, department: department || undefined,
                fromDate: fromDate || undefined, toDate: toDate || undefined,
              }, navigate, setExportError, setIsExporting)
            }}
          >
            {exportButtonLabel(isExporting)}
          </button>
        }
      >
        <div className="attendance-filter-grid">
          <AttendanceField id="employee-report-search" label="Search">
            <input id="employee-report-search" value={search} onChange={(e) => { setSearch(e.target.value); setPage(0) }} placeholder="Name, code, email" />
          </AttendanceField>
          <AttendanceField id="employee-report-status" label="Status">
            <select id="employee-report-status" value={status} onChange={(e) => { setStatus(e.target.value as ReportEmployeeStatus | ''); setPage(0) }}>
              <option value="">All statuses</option>
              <option value="ACTIVE">Active</option>
              <option value="INACTIVE">Inactive</option>
            </select>
          </AttendanceField>
          <AttendanceField id="employee-report-department" label="Department">
            <input id="employee-report-department" value={department} onChange={(e) => { setDepartment(e.target.value); setPage(0) }} />
          </AttendanceField>
          <AttendanceField id="employee-report-from" label="From date">
            <input id="employee-report-from" type="date" value={fromDate} onChange={(e) => { setFromDate(e.target.value); setPage(0) }} />
          </AttendanceField>
          <AttendanceField id="employee-report-to" label="To date">
            <input id="employee-report-to" type="date" value={toDate} onChange={(e) => { setToDate(e.target.value); setPage(0) }} />
          </AttendanceField>
          <AttendanceField id="employee-report-size" label="Rows per page">
            <select id="employee-report-size" value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0) }}>
              {PAGE_SIZES.map((s) => <option key={s} value={s}>{s}</option>)}
            </select>
          </AttendanceField>
        </div>
        {dateError && <p className="employee-error" role="alert">{dateError}</p>}
        {exportError && <p className="employee-error" role="alert">{exportError}</p>}
      </AttendancePanel>

      <AttendanceState isLoading={isLoading} error={error} loadingLabel="Loading employee report...">
        {data && (
          <>
            <section className="attendance-metrics" aria-label="Employee summary">
              <div className="attendance-metric"><span>Total employees</span><strong>{data.summary.totalEmployees}</strong></div>
              <div className="attendance-metric"><span>Active employees</span><strong>{data.summary.activeEmployees}</strong></div>
              <div className="attendance-metric"><span>Inactive employees</span><strong>{data.summary.inactiveEmployees}</strong></div>
            </section>

            <AttendancePanel title="Departments">
              <AttendanceState isLoading={false} error="" empty={data.departments.length === 0} emptyLabel="No department data found.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead><tr><th scope="col">Department</th><th scope="col">Total</th><th scope="col">Active</th><th scope="col">Inactive</th></tr></thead>
                    <tbody>
                      {data.departments.map((d, i) => (
                        <tr key={`${d.department ?? 'unassigned'}-${i}`}>
                          <td data-label="Department">{d.department ?? 'Unassigned'}</td>
                          <td data-label="Total">{d.total}</td>
                          <td data-label="Active">{d.active}</td>
                          <td data-label="Inactive">{d.inactive}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel title="Employee records">
              <AttendanceState isLoading={false} error="" empty={data.rows.content.length === 0} emptyLabel="No employees match these filters.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead><tr><th scope="col">Code</th><th scope="col">Name</th><th scope="col">Email</th><th scope="col">Department</th><th scope="col">Designation</th><th scope="col">Status</th><th scope="col">Joining date</th></tr></thead>
                    <tbody>
                      {data.rows.content.map((row) => (
                        <tr key={row.id}>
                          <td data-label="Code">{row.employeeCode}</td>
                          <td data-label="Name">{row.fullName}</td>
                          <td data-label="Email">{row.workEmail}</td>
                          <td data-label="Department">{row.department ?? '—'}</td>
                          <td data-label="Designation">{row.designation ?? '—'}</td>
                          <td data-label="Status"><span className={statusBadgeClass(row.employmentStatus)}>{labelStatus(row.employmentStatus)}</span></td>
                          <td data-label="Joining date">{formatReportDate(row.joiningDate)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <AttendancePagination page={data.rows.page} size={data.rows.size} totalElements={data.rows.totalElements} totalPages={data.rows.totalPages} label="employees" onPageChange={setPage} />
              </AttendanceState>
            </AttendancePanel>
          </>
        )}
      </AttendanceState>
    </EmployeeWorkspaceLayout>
  )
}


interface AttendanceReportData {
  summary: AttendanceSummaryReport
  rows: reportingApi.PageResponse<DailyAttendanceReportRow>
  monthly: MonthlyAttendanceReport | null
}

export function AttendanceReportPage() {
  const navigate = useNavigate()
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [employeeIdText, setEmployeeIdText] = useState('')
  const [status, setStatus] = useState<ReportAttendanceStatus | ''>('')
  const [defaultMonthly] = useState(() => {
    const now = new Date()
    return { year: String(now.getUTCFullYear()), month: String(now.getUTCMonth() + 1) }
  })
  const [year, setYear] = useState(defaultMonthly.year)
  const [month, setMonth] = useState(defaultMonthly.month)
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(DEFAULT_PAGE_SIZE)
  const [exportError, setExportError] = useState('')
  const [isExporting, setIsExporting] = useState(false)

  const employeeId = employeeIdText.trim() === '' ? null : Number(employeeIdText)
  const employeeIdError = employeeId !== null && (!Number.isInteger(employeeId) || employeeId <= 0)
    ? 'Employee ID must be a positive number.'
    : ''
  const employeeFilter = employeeIdError ? null : employeeId
  const dateError = (fromDate && !isValidIsoDate(fromDate)) || (toDate && !isValidIsoDate(toDate))
    ? 'Dates must use YYYY-MM-DD format.'
    : !isValidDateRange(fromDate, toDate)
      ? 'From date must not be after to date.'
      : ''
  const yearNum = Number(year)
  const monthNum = Number(month)
  const monthError = !isValidYearMonth(yearNum, monthNum) ? 'Year and month are required.' : ''

  const load = useCallback(async (signal: AbortSignal): Promise<AttendanceReportData> => {
    const summary = await reportingApi.getAttendanceSummary(
      { fromDate: fromDate || undefined, toDate: toDate || undefined, employeeId: employeeFilter, status: status || undefined },
      signal,
    )
    const rows = await reportingApi.listDailyAttendanceReport(
      { fromDate: fromDate || undefined, toDate: toDate || undefined, employeeId: employeeFilter, status: status || undefined, page, size },
      signal,
    )
    let monthly: MonthlyAttendanceReport | null = null
    if (isValidYearMonth(yearNum, monthNum)) {
      monthly = await reportingApi.getMonthlyAttendanceReport({ year: yearNum, month: monthNum, employeeId: employeeFilter }, signal)
    }
    return { summary, rows, monthly }
  }, [fromDate, toDate, employeeFilter, status, page, size, yearNum, monthNum])

  const hasInvalidFilter = Boolean(dateError || employeeIdError || monthError)
  const { data, isLoading, error } = useReportingLoader(load, !hasInvalidFilter)
  const summary = data?.summary

  return (
    <EmployeeWorkspaceLayout
      title="Attendance reports"
      subtitle="Filter daily attendance, review summary metrics, and export attendance data."
      eyebrow="REPORTING"
    >
      <AttendancePanel
        title="Filters"
        actions={
          <button type="button" className="employee-secondary-button" disabled={isExporting || hasInvalidFilter}
            onClick={() => {
              if (hasInvalidFilter) return
              void handleExport('attendance', {
                fromDate: fromDate || undefined, toDate: toDate || undefined,
                employeeId: employeeFilter ?? undefined,
                status: status || undefined,
              }, navigate, setExportError, setIsExporting)
            }}
          >{exportButtonLabel(isExporting)}</button>
        }
      >
        <div className="attendance-filter-grid">
          <AttendanceField id="attendance-report-from" label="From date"><input id="attendance-report-from" type="date" value={fromDate} onChange={(e) => { setFromDate(e.target.value); setPage(0) }} /></AttendanceField>
          <AttendanceField id="attendance-report-to" label="To date"><input id="attendance-report-to" type="date" value={toDate} onChange={(e) => { setToDate(e.target.value); setPage(0) }} /></AttendanceField>
          <AttendanceField id="attendance-report-employee" label="Employee ID"><input id="attendance-report-employee" value={employeeIdText} onChange={(e) => { setEmployeeIdText(e.target.value); setPage(0) }} placeholder="Optional" /></AttendanceField>
          <AttendanceField id="attendance-report-status" label="Status">
            <select id="attendance-report-status" value={status} onChange={(e) => { setStatus(e.target.value as ReportAttendanceStatus | ''); setPage(0) }}>
              <option value="">All statuses</option>
              {(['PRESENT','ABSENT','LATE','HALF_DAY','INCOMPLETE','ON_LEAVE','HOLIDAY','WEEK_OFF'] as ReportAttendanceStatus[]).map((s) => <option key={s} value={s}>{labelStatus(s)}</option>)}
            </select>
          </AttendanceField>
          <AttendanceField id="attendance-report-year" label="Monthly year"><input id="attendance-report-year" type="number" value={year} onChange={(e) => setYear(e.target.value)} /></AttendanceField>
          <AttendanceField id="attendance-report-month" label="Monthly month"><input id="attendance-report-month" type="number" min={1} max={12} value={month} onChange={(e) => setMonth(e.target.value)} /></AttendanceField>
          <AttendanceField id="attendance-report-size" label="Rows per page">
            <select id="attendance-report-size" value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0) }}>{PAGE_SIZES.map((s) => <option key={s} value={s}>{s}</option>)}</select>
          </AttendanceField>
        </div>
        {dateError && <p className="employee-error" role="alert">{dateError}</p>}
        {employeeIdError && <p className="employee-error" role="alert">{employeeIdError}</p>}
        {monthError && <p className="employee-error" role="alert">{monthError}</p>}
        {exportError && <p className="employee-error" role="alert">{exportError}</p>}
      </AttendancePanel>

      <AttendanceState isLoading={isLoading} error={error} loadingLabel="Loading attendance report...">
        {data && summary && (
          <>
            <section className="attendance-metrics" aria-label="Attendance summary">
              <div className="attendance-metric"><span>{summary.statusFilter ? 'Displayed records' : 'Total records'}</span><strong>{summary.totalRecords}</strong></div>
              <div className="attendance-metric"><span>Present</span><strong>{summary.PRESENT}</strong></div>
              <div className="attendance-metric"><span>Absent</span><strong>{summary.ABSENT}</strong></div>
              <div className="attendance-metric"><span>Late</span><strong>{summary.LATE}</strong></div>
              <div className="attendance-metric"><span>Incomplete</span><strong>{summary.INCOMPLETE}</strong></div>
              <div className="attendance-metric"><span>Attendance % (unfiltered)</span><strong>{formatPercentage(summary.attendancePercentage)}</strong></div>
            </section>
            {summary.statusFilter && (
              <p className="payroll-note">
                Showing {summary.totalRecords} displayed records for {labelStatus(summary.statusFilter)} of {summary.unfilteredTotalRecords} total records.
              </p>
            )}
            <p className="payroll-note">
              Attendance % uses all {summary.unfilteredTotalRecords} unfiltered records over {summary.chargeableDays} chargeable days ({summary.presentEquivalentDays} present-equivalent days; {summary.derivedAbsentDays} of the chargeable days are derived absences).
            </p>

            <AttendancePanel title="Daily attendance records">
              <AttendanceState isLoading={false} error="" empty={data.rows.content.length === 0} emptyLabel="No attendance records match these filters.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead><tr><th scope="col">Date</th><th scope="col">Employee</th><th scope="col">Status</th><th scope="col">Worked</th><th scope="col">Late</th><th scope="col">Break</th><th scope="col">Policy</th></tr></thead>
                    <tbody>
                      {data.rows.content.map((row, i) => (
                        <tr key={`${row.employeeCode}-${row.workDate}-${i}`}>
                          <td data-label="Date">{formatReportDate(row.workDate)}</td>
                          <td data-label="Employee"><strong>{row.fullName}</strong><span className="attendance-cell-note">{row.employeeCode}</span></td>
                          <td data-label="Status"><span className={statusBadgeClass(row.status)}>{labelStatus(row.status)}</span></td>
                          <td data-label="Worked">{row.workedMinutes}m</td>
                          <td data-label="Late">{row.lateMinutes}m</td>
                          <td data-label="Break">{row.breakMinutes}m</td>
                          <td data-label="Policy">{row.calculationPolicy}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <AttendancePagination page={data.rows.page} size={data.rows.size} totalElements={data.rows.totalElements} totalPages={data.rows.totalPages} label="records" onPageChange={setPage} />
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel title="Monthly summary" description={data.monthly ? `${formatMonth(data.monthly.year, data.monthly.month)}${data.monthly.employeeId ? ` · Employee ${data.monthly.employeeId}` : ''}` : 'Select a valid year and month.'}>
              {data.monthly ? (
                <section className="attendance-metrics" aria-label="Monthly attendance summary">
                  <div className="attendance-metric"><span>Total days</span><strong>{data.monthly.totalDays}</strong></div>
                  <div className="attendance-metric"><span>Present days</span><strong>{data.monthly.presentDays}</strong></div>
                  <div className="attendance-metric"><span>Late days</span><strong>{data.monthly.lateDays}</strong></div>
                  <div className="attendance-metric"><span>Incomplete days</span><strong>{data.monthly.incompleteDays}</strong></div>
                </section>
              ) : <p className="employee-empty-state">Monthly summary unavailable for the selected period.</p>}
            </AttendancePanel>
          </>
        )}
      </AttendanceState>
    </EmployeeWorkspaceLayout>
  )
}

interface PayrollReportData {
  summary: PayrollSummaryReport
  records: reportingApi.PageResponse<PayrollRecordReportRow>
  components: PayrollComponentReportRow[]
  history: reportingApi.PageResponse<PayrollHistoryReportRow>
}

export function PayrollReportPage() {
  const navigate = useNavigate()
  const [defaultPeriod] = useState(() => {
    const now = new Date()
    return { year: now.getUTCFullYear(), month: now.getUTCMonth() + 1 }
  })
  const [year, setYear] = useState(String(defaultPeriod.year))
  const [month, setMonth] = useState(String(defaultPeriod.month))
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(DEFAULT_PAGE_SIZE)
  const [historyPage, setHistoryPage] = useState(0)
  const [historySize, setHistorySize] = useState(DEFAULT_PAGE_SIZE)
  const [exportError, setExportError] = useState('')
  const [isExporting, setIsExporting] = useState(false)

  const yearNum = Number(year)
  const monthNum = Number(month)
  const periodError = !isValidYearMonth(yearNum, monthNum) ? 'Year and month are required.' : ''

  const load = useCallback(async (signal: AbortSignal): Promise<PayrollReportData> => {
    const [summary, records, components, history] = await Promise.all([
      reportingApi.getPayrollSummary({ year: yearNum, month: monthNum }, signal),
      reportingApi.listPayrollRecordReport({ year: yearNum, month: monthNum, page, size }, signal),
      reportingApi.listPayrollComponentReport({ year: yearNum, month: monthNum }, signal),
      reportingApi.listPayrollHistoryReport({ page: historyPage, size: historySize }, signal),
    ])
    return { summary, records, components, history }
  }, [yearNum, monthNum, page, size, historyPage, historySize])

  const hasInvalidFilter = Boolean(periodError)
  const { data, isLoading, error } = useReportingLoader(load, !hasInvalidFilter)

  return (
    <EmployeeWorkspaceLayout
      title="Payroll reports"
      subtitle="Review payroll period totals, records, component breakdown, and history. PAID means marked paid outside system."
      eyebrow="REPORTING"
    >
      <AttendancePanel
        title="Filters"
        actions={
          <button type="button" className="employee-secondary-button" disabled={isExporting || hasInvalidFilter}
            onClick={() => {
              if (hasInvalidFilter) return
              void handleExport('payroll', { year: yearNum, month: monthNum }, navigate, setExportError, setIsExporting)
            }}
          >{exportButtonLabel(isExporting)}</button>
        }
      >
        <div className="attendance-filter-grid">
          <AttendanceField id="payroll-report-year" label="Year"><input id="payroll-report-year" type="number" value={year} onChange={(e) => { setYear(e.target.value); setPage(0) }} /></AttendanceField>
          <AttendanceField id="payroll-report-month" label="Month"><input id="payroll-report-month" type="number" min={1} max={12} value={month} onChange={(e) => { setMonth(e.target.value); setPage(0) }} /></AttendanceField>
          <AttendanceField id="payroll-report-size" label="Rows per page">
            <select id="payroll-report-size" value={size} onChange={(e) => { setSize(Number(e.target.value)); setPage(0) }}>{PAGE_SIZES.map((s) => <option key={s} value={s}>{s}</option>)}</select>
          </AttendanceField>
          <AttendanceField id="payroll-history-size" label="History rows">
            <select id="payroll-history-size" value={historySize} onChange={(e) => { setHistorySize(Number(e.target.value)); setHistoryPage(0) }}>{PAGE_SIZES.map((s) => <option key={s} value={s}>{s}</option>)}</select>
          </AttendanceField>
        </div>
        {periodError && <p className="employee-error" role="alert">{periodError}</p>}
        {exportError && <p className="employee-error" role="alert">{exportError}</p>}
      </AttendancePanel>

      <AttendanceState isLoading={isLoading} error={error} loadingLabel="Loading payroll report...">
        {data && (
          <>
            <section className="attendance-metrics" aria-label="Payroll summary">
              <div className="attendance-metric"><span>Period</span><strong>{formatMonth(data.summary.year, data.summary.month)}</strong></div>
              <div className="attendance-metric"><span>Period status</span><strong>{data.summary.periodStatus ? labelStatus(data.summary.periodStatus) : 'No period'}</strong></div>
              <div className="attendance-metric"><span>Employees</span><strong>{data.summary.employeeCount}</strong></div>
              <div className="attendance-metric"><span>Gross total</span><strong>{formatReportMoney(data.summary.grossTotal)}</strong></div>
              <div className="attendance-metric"><span>Deductions</span><strong>{formatReportMoney(data.summary.deductionsTotal)}</strong></div>
              <div className="attendance-metric"><span>Net total</span><strong>{formatReportMoney(data.summary.netTotal)}</strong></div>
            </section>

            <AttendancePanel title="Status counts" description="PAID means marked paid outside system. Draft is a period state, not a record count.">
              <section className="attendance-metrics" aria-label="Payroll status counts">
                <div className="attendance-metric"><span>Draft period</span><strong>{data.summary.draftPeriod ? 'Yes' : 'No'}</strong></div>
                <div className="attendance-metric"><span>Finalized records</span><strong>{data.summary.statusCounts.FINALIZED}</strong></div>
                <div className="attendance-metric"><span>Marked paid records</span><strong>{data.summary.statusCounts.PAID}</strong></div>
              </section>
            </AttendancePanel>

            <AttendancePanel title="Payroll records">
              <AttendanceState isLoading={false} error="" empty={data.records.content.length === 0} emptyLabel="No payroll records found for this period.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table payroll-table">
                    <thead><tr><th scope="col">Employee</th><th scope="col">Status</th><th scope="col">Gross</th><th scope="col">Deductions</th><th scope="col">Net</th><th scope="col">Currency</th><th scope="col">Period status</th></tr></thead>
                    <tbody>
                      {data.records.content.map((row, i) => (
                        <tr key={`${row.employeeCode}-${i}`}>
                          <td data-label="Employee"><strong>{row.employeeName}</strong><span className="attendance-cell-note">{row.employeeCode}</span></td>
                          <td data-label="Status"><span className={statusBadgeClass(row.status)}>{labelStatus(row.status)}</span></td>
                          <td data-label="Gross">{formatReportMoney(row.grossAmount, row.currency)}</td>
                          <td data-label="Deductions">{formatReportMoney(row.totalDeductions, row.currency)}</td>
                          <td data-label="Net">{formatReportMoney(row.netAmount, row.currency)}</td>
                          <td data-label="Currency">{row.currency}</td>
                          <td data-label="Period status">{labelStatus(row.payrollPeriodStatus)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <AttendancePagination page={data.records.page} size={data.records.size} totalElements={data.records.totalElements} totalPages={data.records.totalPages} label="records" onPageChange={setPage} />
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel title="Component breakdown">
              <AttendanceState isLoading={false} error="" empty={data.components.length === 0} emptyLabel="No payroll components found for this period.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead><tr><th scope="col">Type</th><th scope="col">Name</th><th scope="col">Amount</th><th scope="col">Count</th></tr></thead>
                    <tbody>
                      {data.components.map((row, i) => (
                        <tr key={`${row.type}-${row.name}-${i}`}>
                          <td data-label="Type">{labelStatus(row.type)}</td>
                          <td data-label="Name">{row.name}</td>
                          <td data-label="Amount">{formatReportMoney(row.amount)}</td>
                          <td data-label="Count">{row.count}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel title="Payroll history">
              <AttendanceState isLoading={false} error="" empty={data.history.content.length === 0} emptyLabel="No payroll history found.">
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead><tr><th scope="col">Period</th><th scope="col">Status</th><th scope="col">Employees</th><th scope="col">Net total</th></tr></thead>
                    <tbody>
                      {data.history.content.map((row, i) => (
                        <tr key={`${row.year}-${row.month}-${i}`}>
                          <td data-label="Period">{formatMonth(row.year, row.month)}</td>
                          <td data-label="Status"><span className={statusBadgeClass(row.status)}>{labelStatus(row.status)}</span></td>
                          <td data-label="Employees">{row.employeeCount}</td>
                          <td data-label="Net total">{formatReportMoney(row.netTotal)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <AttendancePagination page={data.history.page} size={data.history.size} totalElements={data.history.totalElements} totalPages={data.history.totalPages} label="periods" onPageChange={setHistoryPage} />
              </AttendanceState>
            </AttendancePanel>
          </>
        )}
      </AttendanceState>
    </EmployeeWorkspaceLayout>
  )
}
