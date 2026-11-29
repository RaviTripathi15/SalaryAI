import { useCallback, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceField,
  AttendancePanel,
  AttendanceState,
} from '../components/AttendanceUi'
import { useAttendanceLoader } from '../hooks/useAttendanceLoader'
import * as attendanceApi from '../api/attendanceApi'
import type {
  AttendanceSettingsResponse,
  AuditRecordResponse,
  CalculationPolicy,
  DailyAttendanceResponse,
  StatusCountResponse,
} from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import {
  formatInstant,
  hasStatus,
  isAbortError,
  statusBadgeClass,
  todayIsoDate,
} from '../utils/attendanceUi'
import { WORKING_DAYS } from '../api/attendanceApi'

const SAVE_FAILURE_MESSAGE =
  'Unable to save attendance settings. Please try again.'

interface DashboardData {
  settings: AttendanceSettingsResponse | null
  counts: StatusCountResponse[]
  overview: attendanceApi.PageResponse<DailyAttendanceResponse>
  audit: attendanceApi.PageResponse<AuditRecordResponse>
}

interface SettingsFormValues {
  timeZoneId: string
  gracePeriodMinutes: string
  calculationPolicy: CalculationPolicy
  defaultStartTime: string
  defaultEndTime: string
  defaultBreakMinutes: string
  defaultWorkingDays: string[]
  payrollLockThrough: string
  version: number
}

function valuesFrom(settings: AttendanceSettingsResponse | null): SettingsFormValues {
  return {
    timeZoneId: settings?.timeZoneId ?? '',
    gracePeriodMinutes: String(settings?.gracePeriodMinutes ?? 15),
    calculationPolicy: settings?.calculationPolicy ?? 'STANDARD',
    defaultStartTime: settings?.defaultStartTime ?? '09:00',
    defaultEndTime: settings?.defaultEndTime ?? '18:00',
    defaultBreakMinutes: String(settings?.defaultBreakMinutes ?? 60),
    defaultWorkingDays: settings
      ? settings.defaultWorkingDays.split(',').map((day) => day.trim()).filter(Boolean)
      : ['MON', 'TUE', 'WED', 'THU', 'FRI'],
    payrollLockThrough: settings?.payrollLockThrough ?? '',
    version: settings?.version ?? 0,
  }
}

function validate(values: SettingsFormValues): string {
  if (values.timeZoneId.trim().length === 0) return 'Time zone is required.'
  if (values.defaultStartTime.length < 5 || values.defaultEndTime.length < 5) {
    return 'Start time and end time are required.'
  }
  if (values.defaultEndTime <= values.defaultStartTime) {
    return 'End time must be after start time.'
  }

  const grace = Number(values.gracePeriodMinutes)
  const breakMinutes = Number(values.defaultBreakMinutes)
  if (!Number.isInteger(grace) || grace < 0 || grace > 240) {
    return 'Grace period must be between 0 and 240 minutes.'
  }
  if (!Number.isInteger(breakMinutes) || breakMinutes < 0 || breakMinutes > 480) {
    return 'Break duration must be between 0 and 480 minutes.'
  }
  if (values.defaultWorkingDays.length === 0) return 'Select at least one working day.'
  if (
    values.payrollLockThrough &&
    !/^\d{4}-\d{2}-\d{2}$/.test(values.payrollLockThrough)
  ) {
    return 'Payroll lock date must use YYYY-MM-DD format.'
  }

  return ''
}

interface SettingsFormProps {
  settings: AttendanceSettingsResponse | null
  onSaved: (message: string) => void
  onInvalid: () => void
}

function SettingsForm({ settings, onSaved, onInvalid }: SettingsFormProps) {
  const [values, setValues] = useState<SettingsFormValues>(() => valuesFrom(settings))
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  function setField<K extends keyof SettingsFormValues>(
    key: K,
    value: SettingsFormValues[K],
  ) {
    setValues((current) => ({ ...current, [key]: value }))
  }

  function toggleDay(day: string) {
    setValues((current) => ({
      ...current,
      defaultWorkingDays: current.defaultWorkingDays.includes(day)
        ? current.defaultWorkingDays.filter((item) => item !== day)
        : [...current.defaultWorkingDays, day].sort(
            (a, b) => WORKING_DAYS.indexOf(a) - WORKING_DAYS.indexOf(b),
          ),
    }))
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    const validationError = validate(values)
    if (validationError) {
      setError(validationError)
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    try {
      const updated = await attendanceApi.updateAttendanceSettings({
        timeZoneId: values.timeZoneId.trim(),
        gracePeriodMinutes: Number(values.gracePeriodMinutes),
        calculationPolicy: values.calculationPolicy,
        defaultStartTime: values.defaultStartTime,
        defaultEndTime: values.defaultEndTime,
        defaultBreakMinutes: Number(values.defaultBreakMinutes),
        defaultWorkingDays: values.defaultWorkingDays.join(','),
        payrollLockThrough: values.payrollLockThrough || null,
        version: values.version,
      })
      setValues(valuesFrom(updated))
      onSaved('Attendance settings saved successfully.')
    } catch (saveError) {
      if (isAbortError(saveError)) return
      const message = await attendanceMutationMessage(
        saveError,
        SAVE_FAILURE_MESSAGE,
        onInvalid,
      )
      if (message !== null) setError(message)
    } finally {
      submitRef.current = false
      setIsSaving(false)
    }
  }

  return (
    <form className="attendance-form-grid" onSubmit={(event) => void handleSubmit(event)} noValidate>
      <AttendanceField id="settings-timezone" label="Time zone">
        <input
          id="settings-timezone"
          name="timeZoneId"
          value={values.timeZoneId}
          maxLength={64}
          onChange={(event) => setField('timeZoneId', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="settings-grace" label="Grace period (minutes)">
        <input
          id="settings-grace"
          name="gracePeriodMinutes"
          type="number"
          min={0}
          max={240}
          value={values.gracePeriodMinutes}
          onChange={(event) => setField('gracePeriodMinutes', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="settings-policy" label="Calculation policy">
        <select
          id="settings-policy"
          name="calculationPolicy"
          value={values.calculationPolicy}
          onChange={(event) =>
            setField('calculationPolicy', event.target.value as CalculationPolicy)
          }
        >
          <option value="STANDARD">Standard</option>
          <option value="FLEXIBLE">Flexible</option>
          <option value="STRICT">Strict</option>
        </select>
      </AttendanceField>

      <AttendanceField id="settings-start" label="Default start time">
        <input
          id="settings-start"
          name="defaultStartTime"
          type="time"
          value={values.defaultStartTime}
          onChange={(event) => setField('defaultStartTime', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="settings-end" label="Default end time">
        <input
          id="settings-end"
          name="defaultEndTime"
          type="time"
          value={values.defaultEndTime}
          onChange={(event) => setField('defaultEndTime', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="settings-break" label="Default break (minutes)">
        <input
          id="settings-break"
          name="defaultBreakMinutes"
          type="number"
          min={0}
          max={480}
          value={values.defaultBreakMinutes}
          onChange={(event) => setField('defaultBreakMinutes', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="settings-lock" label="Payroll lock through">
        <input
          id="settings-lock"
          name="payrollLockThrough"
          type="date"
          value={values.payrollLockThrough}
          onChange={(event) => setField('payrollLockThrough', event.target.value)}
        />
      </AttendanceField>

      <fieldset className="employee-field attendance-days-field">
        <legend>Working days</legend>
        <div className="attendance-day-options">
          {WORKING_DAYS.map((day) => (
            <label key={day}>
              <input
                type="checkbox"
                checked={values.defaultWorkingDays.includes(day)}
                onChange={() => toggleDay(day)}
              />
              {day}
            </label>
          ))}
        </div>
      </fieldset>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Saving...' : settings ? 'Save settings' : 'Configure settings'}
        </button>
      </div>
    </form>
  )
}

function statusLabel(status: string): string {
  return status.replaceAll('_', ' ').toLowerCase().replace(/^./, (letter) => letter.toUpperCase())
}

export default function AttendanceDashboardPage() {
  const navigate = useNavigate()
  const [success, setSuccess] = useState('')

  const loadDashboard = useCallback(async (signal: AbortSignal): Promise<DashboardData> => {
    const date = todayIsoDate()
    const settingsRequest = attendanceApi
      .getAttendanceSettings(signal)
      .catch((error: unknown) => {
        if (hasStatus(error, 400)) return null
        throw error
      })

    const [settings, counts, overview, audit] = await Promise.all([
      settingsRequest,
      attendanceApi.getDailyStatusCounts(date, signal),
      attendanceApi.getDailyOverview({ date, page: 0, size: 20 }, signal),
      attendanceApi.listAuditRecords({ page: 0, size: 8 }, signal),
    ])

    return { settings, counts, overview, audit }
  }, [])

  const { data, isLoading, error, reload } = useAttendanceLoader(loadDashboard)

  function handleSaved(message: string) {
    setSuccess(message)
    if (message) void reload()
  }

  const countMap = new Map((data?.counts ?? []).map((item) => [item.status, item.total]))

  return (
    <EmployeeWorkspaceLayout
      title="Attendance overview"
      subtitle="Review today's attendance posture, configuration, and recent audit activity."
      eyebrow="ATTENDANCE MANAGEMENT"
      success={success}
    >
      <AttendanceState
        isLoading={isLoading}
        error={error}
        loadingLabel="Loading attendance overview..."
      >
        {data && (
          <div className="attendance-page-grid">
            <section className="attendance-metrics" aria-label="Today's attendance status counts">
              {attendanceApi.ATTENDANCE_STATUSES.map((status) => (
                <div className="attendance-metric" key={status}>
                  <span>{statusLabel(status)}</span>
                  <strong>{countMap.get(status) ?? 0}</strong>
                </div>
              ))}
            </section>

            <AttendancePanel
              title="Today's records"
              description={`Attendance recorded for ${todayIsoDate()}.`}
              actions={
                <Link className="employee-secondary-button" to="/organization/attendance/daily">
                  Open daily attendance
                </Link>
              }
            >
              <AttendanceState
                isLoading={false}
                error=""
                empty={data.overview.content.length === 0}
                emptyLabel="No attendance records have been created for today."
              >
                <div className="employee-table-wrap">
                  <table className="employee-table attendance-table">
                    <thead>
                      <tr>
                        <th scope="col">Employee</th>
                        <th scope="col">Status</th>
                        <th scope="col">First check-in</th>
                        <th scope="col">Last check-out</th>
                        <th scope="col">Worked</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.overview.content.map((record) => (
                        <tr key={record.id}>
                          <td data-label="Employee">
                            <strong>{record.employeeName}</strong>
                            <span className="attendance-cell-note">{record.employeeCode}</span>
                          </td>
                          <td data-label="Status">
                            <span className={statusBadgeClass(record.status)}>{statusLabel(record.status)}</span>
                          </td>
                          <td data-label="First check-in">{formatInstant(record.firstCheckIn)}</td>
                          <td data-label="Last check-out">{formatInstant(record.lastCheckOut)}</td>
                          <td data-label="Worked">{record.workedMinutes}m</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel
              title="Recent audit activity"
              description="The latest changes recorded by the attendance service."
            >
              <AttendanceState
                isLoading={false}
                error=""
                empty={data.audit.content.length === 0}
                emptyLabel="No audit activity has been recorded yet."
              >
                <ul className="attendance-activity-list">
                  {data.audit.content.map((record) => (
                    <li key={record.id}>
                      <div>
                        <strong>{record.action.replaceAll('_', ' ')}</strong>
                        <span>{record.entityType} #{record.entityId}</span>
                      </div>
                      <div>
                        <span>{record.actor}</span>
                        <time>{formatInstant(record.occurredAt)}</time>
                      </div>
                    </li>
                  ))}
                </ul>
              </AttendanceState>
            </AttendancePanel>

            <AttendancePanel
              title="Attendance settings"
              description="These values control work dates, working days, and payroll locking."
            >
              {!data.settings && (
                <p className="attendance-notice">
                  Attendance settings are not configured yet. Save this form to create them.
                </p>
              )}
              <SettingsForm
                key={data.settings ? `${data.settings.id}-${data.settings.version}` : 'new'}
                settings={data.settings}
                onSaved={handleSaved}
                onInvalid={() => navigate('/', { replace: true })}
              />
            </AttendancePanel>

            <AttendancePanel
              title="More attendance tools"
              description="Use the workspace navigation for detailed management screens."
            >
              <div className="attendance-link-grid">
                <Link to="/organization/attendance/history">Employee history</Link>
                <Link to="/organization/attendance/monthly">Monthly summary</Link>
                <Link to="/organization/attendance/recording">Check in / out</Link>
                <Link to="/organization/attendance/schedules">Schedules and assignments</Link>
                <Link to="/organization/attendance/leave">Leave management</Link>
                <Link to="/organization/attendance/holidays">Holidays</Link>
                <Link to="/organization/attendance/corrections">Corrections and audit</Link>
                <Link to="/organization/attendance/daily">Daily attendance</Link>
              </div>
            </AttendancePanel>
          </div>
        )}
      </AttendanceState>
    </EmployeeWorkspaceLayout>
  )
}
