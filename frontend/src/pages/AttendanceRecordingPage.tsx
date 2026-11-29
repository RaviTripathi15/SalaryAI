import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceConfirmDialog,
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
  AttendanceSettingsResponse,
  AttendanceEventType,
  PunchResponse,
} from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import {
  formatDate,
  formatInstant,
  hasStatus,
  isAbortError,
  statusBadgeClass,
} from '../utils/attendanceUi'

const PUNCH_FAILURE_MESSAGE = 'Unable to record attendance. Please try again.'

function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `punch-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

export default function AttendanceRecordingPage() {
  const navigate = useNavigate()
  const [employeeId, setEmployeeId] = useState<number | ''>('')
  const [idempotencyKey, setIdempotencyKey] = useState('')
  const [occurredAt, setOccurredAt] = useState('')
  const [formError, setFormError] = useState('')
  const [result, setResult] = useState('')
  const [busy, setBusy] = useState<AttendanceEventType | null>(null)
  const [pendingPunch, setPendingPunch] = useState<AttendanceEventType | null>(null)
  const [eventPage, setEventPage] = useState(0)
  const submitRef = useRef(false)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        {
          page: 0,
          size: 100,
          sortBy: 'employeeCode',
          sortDirection: 'asc',
          status: 'ACTIVE',
        },
        signal,
      ),
    [],
  )

  const loadSettings = useCallback(
    async (signal: AbortSignal): Promise<AttendanceSettingsResponse | null> => {
      try {
        return await attendanceApi.getAttendanceSettings(signal)
      } catch (error) {
        if (hasStatus(error, 400)) return null
        throw error
      }
    },
    [],
  )

  const loadEvents = useCallback(
    (signal: AbortSignal): Promise<attendanceApi.PageResponse<AttendanceEventResponse>> =>
      attendanceApi.listEvents(
        {
          page: eventPage,
          size: 20,
          employeeId: employeeId === '' ? null : employeeId,
        },
        signal,
      ),
    [employeeId, eventPage],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const settings = useAttendanceLoader(loadSettings)
  const events = useAttendanceLoader(loadEvents)

  function requestPunch(eventType: AttendanceEventType) {
    if (submitRef.current) return

    setResult('')
    if (employeeId === '') {
      setFormError('Select an employee before recording attendance.')
      return
    }
    if (idempotencyKey.trim().length === 0) {
      setFormError('Provide an idempotency key so repeated submissions are safe.')
      return
    }
    if (occurredAt && Number.isNaN(new Date(occurredAt).getTime())) {
      setFormError('Enter a valid occurrence time.')
      return
    }

    setFormError('')
    setPendingPunch(eventType)
  }

  async function recordPunch(eventType: AttendanceEventType) {
    if (submitRef.current) return
    if (typeof employeeId !== 'number') {
      setBusy(null)
      setFormError('Select an employee before recording attendance.')
      return
    }

    let occurredInstant: string | null = null
    if (occurredAt) {
      occurredInstant = new Date(occurredAt).toISOString()
    }

    submitRef.current = true
    setBusy(eventType)
    setFormError('')
    setResult('')

    const request: attendanceApi.PunchRequest = {
      employeeId,
      idempotencyKey: idempotencyKey.trim(),
      occurredAt: occurredInstant,
    }

    try {
      const response: PunchResponse =
        eventType === 'CHECK_IN'
          ? await attendanceApi.checkIn(request)
          : await attendanceApi.checkOut(request)

      setResult(
        response.duplicateRequest
          ? `Duplicate ${eventType === 'CHECK_IN' ? 'check-in' : 'check-out'} was ignored safely.`
          : `${eventType === 'CHECK_IN' ? 'Check-in' : 'Check-out'} recorded successfully.`,
      )
      setIdempotencyKey('')
      setOccurredAt('')
      await events.reload()
    } catch (error) {
      if (isAbortError(error)) return
      const message = await attendanceMutationMessage(
        error,
        PUNCH_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setFormError(message)
    } finally {
      submitRef.current = false
      setBusy(null)
      setPendingPunch(null)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Check in / out"
      subtitle="Record punches with an idempotency key and inspect the resulting event history."
      eyebrow="ATTENDANCE MANAGEMENT"
    >
      <AttendancePanel
        title="Record attendance"
        description="Leave the occurrence time empty to use the server time in the organization time zone."
      >
        <div className="attendance-filter-grid">
          <AttendanceEmployeeSelect
            id="punch-employee"
            label="Employee"
            employees={employees.data?.content ?? []}
            truncated={(employees.data?.totalElements ?? 0) > (employees.data?.content.length ?? 0)}
            value={employeeId}
            required
            onChange={(value) => {
              setEmployeeId(value)
              setEventPage(0)
            }}
          />

          <AttendanceField
            id="punch-idempotency-key"
            label="Idempotency key"
            hint="Use a unique key for each real punch. Replaying the same key is safe."
          >
            <div className="attendance-input-with-action">
              <input
                id="punch-idempotency-key"
                name="idempotencyKey"
                value={idempotencyKey}
                maxLength={100}
                onChange={(event) => setIdempotencyKey(event.target.value)}
                required
              />
              <button
                type="button"
                className="employee-secondary-button"
                onClick={() => setIdempotencyKey(newIdempotencyKey())}
                disabled={busy !== null}
              >
                Generate
              </button>
            </div>
          </AttendanceField>

          <AttendanceField id="punch-occurred-at" label="Occurrence time (optional)">
            <input
              id="punch-occurred-at"
              name="occurredAt"
              type="datetime-local"
              value={occurredAt}
              onChange={(event) => setOccurredAt(event.target.value)}
            />
          </AttendanceField>
        </div>

        {settings.data && (
          <p className="attendance-notice">
            Organization time zone: <strong>{settings.data.timeZoneId}</strong>
          </p>
        )}

        {formError && (
          <p className="employee-error" role="alert">
            {formError}
          </p>
        )}
        {result && (
          <p className="employee-success" role="status">
            {result}
          </p>
        )}

        <div className="attendance-actions">
          <button
            type="button"
            className="employee-primary-button"
            onClick={() => requestPunch('CHECK_IN')}
            disabled={busy !== null}
          >
            {busy === 'CHECK_IN' ? 'Recording...' : 'Check in'}
          </button>
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() => requestPunch('CHECK_OUT')}
            disabled={busy !== null}
          >
            {busy === 'CHECK_OUT' ? 'Recording...' : 'Check out'}
          </button>
        </div>
      </AttendancePanel>

      <AttendancePanel title="Recent punch events">
        <AttendanceState
          isLoading={events.isLoading}
          error={events.error}
          empty={(events.data?.content.length ?? 0) === 0}
          loadingLabel="Loading punch events..."
          emptyLabel="No punch events have been recorded yet."
        >
          {events.data && (
            <>
              <ul className="attendance-activity-list">
                {events.data.content.map((event) => (
                  <li key={event.id}>
                    <div>
                      <strong>{event.eventType === 'CHECK_IN' ? 'Check in' : 'Check out'}</strong>
                      <span>Employee #{event.employeeId}</span>
                    </div>
                    <div>
                      <time>{formatInstant(event.occurredAt)}</time>
                      <span>
                        {formatDate(event.workDate)} · {event.timeZoneId}
                      </span>
                    </div>
                  </li>
                ))}
              </ul>
              <AttendancePagination
                page={events.data.page}
                size={events.data.size}
                totalElements={events.data.totalElements}
                totalPages={events.data.totalPages}
                label="punch events"
                onPageChange={setEventPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      {pendingPunch !== null && (
        <AttendanceConfirmDialog
          title={pendingPunch === 'CHECK_IN' ? 'Confirm check-in' : 'Confirm check-out'}
          message={`Record a ${pendingPunch === 'CHECK_IN' ? 'check-in' : 'check-out'} for this employee using the provided idempotency key?`}
          confirmLabel={pendingPunch === 'CHECK_IN' ? 'Check in' : 'Check out'}
          busy={busy !== null}
          onCancel={() => setPendingPunch(null)}
          onConfirm={() => void recordPunch(pendingPunch)}
        />
      )}

      {settings.data?.payrollLockThrough && (
        <AttendancePanel title="Payroll lock">
          <p className="attendance-notice">
            Corrections are locked through {settings.data.payrollLockThrough}. Punches for locked work
            dates are blocked, and replays are checked against their original work date.
            {' '}
            <span className={statusBadgeClass('PRESENT')}>Active lock</span>
          </p>
        </AttendancePanel>
      )}
    </EmployeeWorkspaceLayout>
  )
}
