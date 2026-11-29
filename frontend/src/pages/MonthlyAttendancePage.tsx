import { useCallback, useState } from 'react'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceEmployeeSelect,
  AttendanceField,
  AttendancePanel,
  AttendanceState,
} from '../components/AttendanceUi'
import { useAttendanceLoader } from '../hooks/useAttendanceLoader'
import { listEmployees } from '../api/employeeApi'
import type { EmployeePage } from '../api/employeeApi'
import * as attendanceApi from '../api/attendanceApi'
import type { MonthlySummaryResponse } from '../api/attendanceApi'
import { todayIsoDate } from '../utils/attendanceUi'

function statusLabel(status: string): string {
  return status.replaceAll('_', ' ').toLowerCase().replace(/^./, (letter) => letter.toUpperCase())
}

export default function MonthlyAttendancePage() {
  const today = todayIsoDate()
  const [year, setYear] = useState(Number(today.slice(0, 4)))
  const [month, setMonth] = useState(Number(today.slice(5, 7)))
  const [employeeId, setEmployeeId] = useState<number | ''>('')

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        { page: 0, size: 100, sortBy: 'employeeCode', sortDirection: 'asc' },
        signal,
      ),
    [],
  )

  const loadSummary = useCallback(
    (signal: AbortSignal): Promise<MonthlySummaryResponse> =>
      attendanceApi.getMonthlySummary(
        {
          year,
          month,
          employeeId: employeeId === '' ? null : employeeId,
        },
        signal,
      ),
    [employeeId, month, year],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const summary = useAttendanceLoader(loadSummary)
  const report = summary.data

  return (
    <EmployeeWorkspaceLayout
      title="Monthly attendance summary"
      subtitle="Review organization-wide or employee-specific monthly attendance counts."
      eyebrow="ATTENDANCE MANAGEMENT"
    >
      <AttendancePanel title="Summary filters" description="Select the reporting month.">
        <div className="attendance-filter-grid">
          <AttendanceField id="monthly-year" label="Year">
            <input
              id="monthly-year"
              name="year"
              type="number"
              min={2000}
              max={2100}
              value={year}
              onChange={(event) => setYear(Number(event.target.value))}
              required
            />
          </AttendanceField>

          <AttendanceField id="monthly-month" label="Month">
            <select
              id="monthly-month"
              name="month"
              value={month}
              onChange={(event) => setMonth(Number(event.target.value))}
              required
            >
              {Array.from({ length: 12 }, (_, index) => index + 1).map((value) => (
                <option key={value} value={value}>
                  {new Intl.DateTimeFormat('en-US', { month: 'long' }).format(
                    new Date(Date.UTC(2000, value - 1, 1)),
                  )}
                </option>
              ))}
            </select>
          </AttendanceField>

          <AttendanceEmployeeSelect
            id="monthly-employee"
            label="Employee"
            employees={employees.data?.content ?? []}
            truncated={(employees.data?.totalElements ?? 0) > (employees.data?.content.length ?? 0)}
            value={employeeId}
            placeholder="All employees"
            onChange={setEmployeeId}
          />
        </div>
      </AttendancePanel>

      <AttendancePanel
        title={`Monthly counts for ${year}-${String(month).padStart(2, '0')}`}
        description={
          employeeId === ''
            ? 'Counts include every employee in your organization.'
            : 'Counts are limited to the selected employee.'
        }
      >
        <AttendanceState
          isLoading={summary.isLoading}
          error={summary.error}
          loadingLabel="Loading monthly summary..."
        >
          {report && (
            <div className="attendance-page-grid">
              <section className="attendance-metrics" aria-label="Monthly headline counts">
                <div className="attendance-metric">
                  <span>Total days</span>
                  <strong>{report.totalDays}</strong>
                </div>
                <div className="attendance-metric attendance-metric-success">
                  <span>Present days</span>
                  <strong>{report.presentDays}</strong>
                </div>
                <div className="attendance-metric attendance-metric-warning">
                  <span>Late days</span>
                  <strong>{report.lateDays}</strong>
                </div>
                <div className="attendance-metric attendance-metric-warning">
                  <span>Incomplete days</span>
                  <strong>{report.incompleteDays}</strong>
                </div>
              </section>

              <div className="attendance-detail-grid">
                {attendanceApi.ATTENDANCE_STATUSES.map((status) => (
                  <div className="attendance-detail-row" key={status}>
                    <dt>{statusLabel(status)}</dt>
                    <dd>{report.statusCounts[status] ?? 0}</dd>
                  </div>
                ))}
              </div>
            </div>
          )}
        </AttendanceState>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}
