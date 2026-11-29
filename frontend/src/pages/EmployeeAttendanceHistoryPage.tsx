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
  AttendanceEventResponse,
  AttendanceStatus,
  DailyAttendanceResponse,
} from '../api/attendanceApi'
import {
  formatDate,
  formatInstant,
  statusBadgeClass,
  todayIsoDate,
} from '../utils/attendanceUi'

interface HistoryData {
  daily: attendanceApi.PageResponse<DailyAttendanceResponse>
  events: attendanceApi.PageResponse<AttendanceEventResponse>
}

function statusLabel(status: string): string {
  return status.replaceAll('_', ' ').toLowerCase().replace(/^./, (letter) => letter.toUpperCase())
}

function startOfMonthIso(): string {
  const today = todayIsoDate()
  return `${today.slice(0, 7)}-01`
}

export default function EmployeeAttendanceHistoryPage() {
  const [employeeId, setEmployeeId] = useState<number | ''>('')
  const [fromDate, setFromDate] = useState(startOfMonthIso)
  const [toDate, setToDate] = useState(todayIsoDate)
  const [status, setStatus] = useState<AttendanceStatus | ''>('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        { page: 0, size: 100, sortBy: 'employeeCode', sortDirection: 'asc' },
        signal,
      ),
    [],
  )

  const loadHistory = useCallback(
    async (signal: AbortSignal): Promise<HistoryData> => {
      const selectedEmployee = employeeId === '' ? null : employeeId
      const [daily, events] = await Promise.all([
        attendanceApi.listDailyAttendance(
          {
            page,
            size,
            sortBy: 'workDate',
            sortDirection: 'desc',
            employeeId: selectedEmployee,
            fromDate,
            toDate,
            status: status === '' ? null : status,
          },
          signal,
        ),
        attendanceApi.listEvents(
          {
            page,
            size,
            employeeId: selectedEmployee,
            fromDate,
            toDate,
          },
          signal,
        ),
      ])

      return { daily, events }
    },
    [employeeId, fromDate, page, size, status, toDate],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const history = useAttendanceLoader(loadHistory)

  return (
    <EmployeeWorkspaceLayout
      title="Employee attendance history"
      subtitle="Inspect calculated daily records alongside the raw punch events that produced them."
      eyebrow="ATTENDANCE MANAGEMENT"
    >
      <AttendancePanel title="History filters" description="Select an employee and date range.">
        <div className="attendance-filter-grid">
          <AttendanceEmployeeSelect
            id="history-employee"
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

          <AttendanceField id="history-from" label="From date">
            <input
              id="history-from"
              name="fromDate"
              type="date"
              value={fromDate}
              onChange={(event) => {
                setFromDate(event.target.value)
                setPage(0)
              }}
              required
            />
          </AttendanceField>

          <AttendanceField id="history-to" label="To date">
            <input
              id="history-to"
              name="toDate"
              type="date"
              value={toDate}
              onChange={(event) => {
                setToDate(event.target.value)
                setPage(0)
              }}
              required
            />
          </AttendanceField>

          <AttendanceField id="history-status" label="Status">
            <select
              id="history-status"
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

          <AttendanceField id="history-page-size" label="Rows per page">
            <select
              id="history-page-size"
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
            </select>
          </AttendanceField>
        </div>
      </AttendancePanel>

      <AttendancePanel title="Calculated daily records">
        <AttendanceState
          isLoading={history.isLoading}
          error={history.error}
          empty={(history.data?.daily.content.length ?? 0) === 0}
          loadingLabel="Loading employee history..."
          emptyLabel="No daily attendance records match this history filter."
        >
          {history.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Work date</th>
                      <th scope="col">Status</th>
                      <th scope="col">Check-in</th>
                      <th scope="col">Check-out</th>
                      <th scope="col">Worked</th>
                      <th scope="col">Late</th>
                      <th scope="col">Break</th>
                    </tr>
                  </thead>
                  <tbody>
                    {history.data.daily.content.map((record) => (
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
                        <td data-label="Check-in">{formatInstant(record.firstCheckIn)}</td>
                        <td data-label="Check-out">{formatInstant(record.lastCheckOut)}</td>
                        <td data-label="Worked">{record.workedMinutes}m</td>
                        <td data-label="Late">{record.lateMinutes}m</td>
                        <td data-label="Break">{record.breakMinutes}m</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <AttendancePagination
                page={history.data.daily.page}
                size={history.data.daily.size}
                totalElements={history.data.daily.totalElements}
                totalPages={history.data.daily.totalPages}
                label="daily records"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      <AttendancePanel
        title="Raw punch events"
        description="Events are immutable and ordered by the time they occurred."
      >
        <AttendanceState
          isLoading={false}
          error={history.error}
          empty={(history.data?.events.content.length ?? 0) === 0}
          loadingLabel="Loading punch events..."
          emptyLabel="No punch events match this history filter."
        >
          {history.data && (
            <ul className="attendance-activity-list attendance-event-list">
              {history.data.events.content.map((event) => (
                <li key={event.id}>
                  <div>
                    <strong>{event.eventType === 'CHECK_IN' ? 'Check in' : 'Check out'}</strong>
                    <span>Employee #{event.employeeId}</span>
                  </div>
                  <div>
                    <time>{formatInstant(event.occurredAt)}</time>
                    <span>{formatDate(event.workDate)} · {event.timeZoneId}</span>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </AttendanceState>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}
