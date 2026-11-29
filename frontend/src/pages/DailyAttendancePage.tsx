import { useCallback, useState } from 'react'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceEmployeeSelect,
  AttendanceField,
  AttendancePanel,
  AttendancePagination,
  AttendanceState,
} from '../components/AttendanceUi'
import { useAttendanceLoader } from '../hooks/useAttendanceLoader'
import { listEmployees } from '../api/employeeApi'
import type { EmployeePage } from '../api/employeeApi'
import * as attendanceApi from '../api/attendanceApi'
import type {
  AttendanceSortField,
  AttendanceStatus,
  DailyAttendanceResponse,
  SortDirection,
  StatusCountResponse,
} from '../api/attendanceApi'
import {
  formatDate,
  formatInstant,
  statusBadgeClass,
  todayIsoDate,
} from '../utils/attendanceUi'

const SORT_FIELDS: AttendanceSortField[] = [
  'workDate',
  'status',
  'employee.employeeCode',
  'employee.firstName',
  'employee.lastName',
  'firstCheckIn',
  'lastCheckOut',
  'workedMinutes',
  'createdAt',
  'updatedAt',
]

interface DailyData {
  page: attendanceApi.PageResponse<DailyAttendanceResponse>
  counts: StatusCountResponse[]
}

function statusLabel(status: string): string {
  return status.replaceAll('_', ' ').toLowerCase().replace(/^./, (letter) => letter.toUpperCase())
}

export default function DailyAttendancePage() {
  const [date, setDate] = useState(todayIsoDate)
  const [employeeId, setEmployeeId] = useState<number | ''>('')
  const [status, setStatus] = useState<AttendanceStatus | ''>('')
  const [sortBy, setSortBy] = useState<AttendanceSortField>('workDate')
  const [sortDirection, setSortDirection] = useState<SortDirection>('asc')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        {
          page: 0,
          size: 100,
          sortBy: 'employeeCode',
          sortDirection: 'asc',
        },
        signal,
      ),
    [],
  )

  const loadDaily = useCallback(
    async (signal: AbortSignal): Promise<DailyData> => {
      const [records, counts] = await Promise.all([
        attendanceApi.listDailyAttendance(
          {
            page,
            size,
            sortBy,
            sortDirection,
            employeeId: employeeId === '' ? null : employeeId,
            fromDate: date,
            toDate: date,
            status: status === '' ? null : status,
          },
          signal,
        ),
        attendanceApi.getDailyStatusCounts(date, signal),
      ])

      return { page: records, counts }
    },
    [date, employeeId, page, size, sortBy, sortDirection, status],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const daily = useAttendanceLoader(loadDaily)
  const countMap = new Map((daily.data?.counts ?? []).map((item) => [item.status, item.total]))
  const metricsUnavailable = daily.isLoading || daily.error !== ''

  return (
    <EmployeeWorkspaceLayout
      title="Daily attendance"
      subtitle="Filter the authoritative daily records produced from punches, schedules, leave, and holidays."
      eyebrow="ATTENDANCE MANAGEMENT"
    >
      <AttendancePanel
        title="Daily filters"
        description="Choose a work date and optional employee or status filters."
      >
        <div className="attendance-filter-grid">
          <AttendanceField id="daily-date" label="Work date">
            <input
              id="daily-date"
              name="date"
              type="date"
              value={date}
              onChange={(event) => {
                setDate(event.target.value)
                setPage(0)
              }}
              required
            />
          </AttendanceField>

          <AttendanceEmployeeSelect
            id="daily-employee"
            label="Employee"
            employees={employees.data?.content ?? []}
            truncated={(employees.data?.totalElements ?? 0) > (employees.data?.content.length ?? 0)}
            value={employeeId}
            placeholder="All employees"
            onChange={(value) => {
              setEmployeeId(value)
              setPage(0)
            }}
          />

          <AttendanceField id="daily-status" label="Status">
            <select
              id="daily-status"
              name="status"
              value={status}
              onChange={(event) => {
                setStatus(event.target.value as AttendanceStatus | '')
                setPage(0)
              }}
            >
              <option value="">All statuses</option>
              {attendanceApi.ATTENDANCE_STATUSES.map((item) => (
                <option key={item} value={item}>
                  {statusLabel(item)}
                </option>
              ))}
            </select>
          </AttendanceField>

          <AttendanceField id="daily-sort-field" label="Sort by">
            <select
              id="daily-sort-field"
              name="sortBy"
              value={sortBy}
              onChange={(event) => {
                setSortBy(event.target.value as AttendanceSortField)
                setPage(0)
              }}
            >
              {SORT_FIELDS.map((field) => (
                <option key={field} value={field}>
                  {field}
                </option>
              ))}
            </select>
          </AttendanceField>

          <AttendanceField id="daily-sort-direction" label="Sort direction">
            <select
              id="daily-sort-direction"
              name="sortDirection"
              value={sortDirection}
              onChange={(event) => {
                setSortDirection(event.target.value as SortDirection)
                setPage(0)
              }}
            >
              <option value="asc">Ascending</option>
              <option value="desc">Descending</option>
            </select>
          </AttendanceField>

          <AttendanceField id="daily-page-size" label="Rows per page">
            <select
              id="daily-page-size"
              name="size"
              value={size}
              onChange={(event) => {
                setSize(Number(event.target.value))
                setPage(0)
              }}
            >
              <option value={10}>10</option>
              <option value={20}>20</option>
              <option value={50}>50</option>
              <option value={100}>100</option>
            </select>
          </AttendanceField>
        </div>
      </AttendancePanel>

      <section className="attendance-metrics" aria-label="Status counts for selected date">
        {attendanceApi.ATTENDANCE_STATUSES.map((item) => (
          <div className="attendance-metric" key={item}>
            <span>{statusLabel(item)}</span>
            <strong>{metricsUnavailable ? '—' : (countMap.get(item) ?? 0)}</strong>
          </div>
        ))}
      </section>

      <AttendancePanel title="Daily records">
        <AttendanceState
          isLoading={daily.isLoading}
          error={daily.error}
          empty={(daily.data?.page.content.length ?? 0) === 0}
          loadingLabel="Loading daily attendance..."
          emptyLabel="No daily attendance records match these filters."
        >
          {daily.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Work date</th>
                      <th scope="col">Status</th>
                      <th scope="col">First check-in</th>
                      <th scope="col">Last check-out</th>
                      <th scope="col">Worked</th>
                      <th scope="col">Late</th>
                      <th scope="col">Version</th>
                    </tr>
                  </thead>
                  <tbody>
                    {daily.data.page.content.map((record) => (
                      <tr key={record.id}>
                        <td data-label="Employee">
                          <strong>{record.employeeName}</strong>
                          <span className="attendance-cell-note">{record.employeeCode}</span>
                        </td>
                        <td data-label="Work date">{formatDate(record.workDate)}</td>
                        <td data-label="Status">
                          <span className={statusBadgeClass(record.status)}>
                            {statusLabel(record.status)}
                          </span>
                        </td>
                        <td data-label="First check-in">{formatInstant(record.firstCheckIn)}</td>
                        <td data-label="Last check-out">{formatInstant(record.lastCheckOut)}</td>
                        <td data-label="Worked">{record.workedMinutes}m</td>
                        <td data-label="Late">{record.lateMinutes}m</td>
                        <td data-label="Version">{record.version}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <AttendancePagination
                page={daily.data.page.page}
                size={daily.data.page.size}
                totalElements={daily.data.page.totalElements}
                totalPages={daily.data.page.totalPages}
                label="records"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}
