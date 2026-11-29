import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceConfirmDialog,
  AttendanceEmployeeSelect,
  AttendanceField,
  AttendancePanel,
  AttendanceState,
} from '../components/AttendanceUi'
import { useAttendanceLoader } from '../hooks/useAttendanceLoader'
import { listEmployees } from '../api/employeeApi'
import type { Employee, EmployeePage } from '../api/employeeApi'
import * as attendanceApi from '../api/attendanceApi'
import type {
  ScheduleAssignmentResponse,
  ScheduleResponse,
} from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import { formatDate } from '../utils/attendanceUi'
import { WORKING_DAYS } from '../api/attendanceApi'

const SAVE_FAILURE_MESSAGE = 'Unable to save the attendance record. Please try again.'
const DELETE_FAILURE_MESSAGE = 'Unable to delete the attendance record. Please try again.'

interface ScheduleFormValues {
  name: string
  startTime: string
  endTime: string
  breakMinutes: string
  workingDays: string[]
  effectiveFrom: string
  effectiveTo: string
  active: boolean
  overnight: boolean
}

function scheduleValues(schedule: ScheduleResponse | null): ScheduleFormValues {
  return {
    name: schedule?.name ?? '',
    startTime: schedule?.startTime.slice(0, 5) ?? '09:00',
    endTime: schedule?.endTime.slice(0, 5) ?? '18:00',
    breakMinutes: String(schedule?.breakMinutes ?? 60),
    workingDays: schedule
      ? schedule.workingDays.split(',').map((day) => day.trim()).filter(Boolean)
      : ['MON', 'TUE', 'WED', 'THU', 'FRI'],
    effectiveFrom: schedule?.effectiveFrom ?? '',
    effectiveTo: schedule?.effectiveTo ?? '',
    active: schedule?.active ?? true,
    overnight: schedule?.overnight ?? false,
  }
}

interface RecordFormProps<T> {
  item: T | null
  onSaved: (message: string) => void
  onInvalid: () => void
}

function ScheduleForm({ item, onSaved, onInvalid }: RecordFormProps<ScheduleResponse>) {
  const [values, setValues] = useState<ScheduleFormValues>(() => scheduleValues(item))
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  function setField<K extends keyof ScheduleFormValues>(
    key: K,
    value: ScheduleFormValues[K],
  ) {
    setValues((current) => ({ ...current, [key]: value }))
  }

  function toggleDay(day: string) {
    setValues((current) => ({
      ...current,
      workingDays: current.workingDays.includes(day)
        ? current.workingDays.filter((value) => value !== day)
        : [...current.workingDays, day].sort(
            (a, b) => WORKING_DAYS.indexOf(a) - WORKING_DAYS.indexOf(b),
          ),
    }))
  }

  function validate(): string {
    if (values.name.trim().length === 0) return 'Name is required.'
    if (values.startTime.length < 5 || values.endTime.length < 5) {
      return 'Start time and end time are required.'
    }
    if (!values.overnight && values.endTime <= values.startTime) {
      return 'End time must be after start time unless the schedule is overnight.'
    }
    const breakMinutes = Number(values.breakMinutes)
    if (!Number.isInteger(breakMinutes) || breakMinutes < 0 || breakMinutes > 480) {
      return 'Break duration must be between 0 and 480 minutes.'
    }
    if (values.workingDays.length === 0) return 'Select at least one working day.'
    if (!/^\d{4}-\d{2}-\d{2}$/.test(values.effectiveFrom)) {
      return 'Effective from date is required.'
    }
    if (
      values.effectiveTo &&
      (/^\d{4}-\d{2}-\d{2}$/.test(values.effectiveTo) === false ||
        values.effectiveTo < values.effectiveFrom)
    ) {
      return 'Effective to date must not be before effective from date.'
    }
    return ''
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    const validationError = validate()
    if (validationError) {
      setError(validationError)
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    const payload: attendanceApi.ScheduleRequest = {
      name: values.name.trim(),
      startTime: values.startTime,
      endTime: values.endTime,
      breakMinutes: Number(values.breakMinutes),
      workingDays: values.workingDays.join(','),
      effectiveFrom: values.effectiveFrom,
      effectiveTo: values.effectiveTo || null,
      active: values.active,
      overnight: values.overnight,
      version: item?.version ?? null,
    }

    try {
      if (item) {
        await attendanceApi.updateSchedule(item.id, payload)
        onSaved('Schedule updated successfully.')
      } else {
        await attendanceApi.createSchedule(payload)
        onSaved('Schedule created successfully.')
      }
      setValues(scheduleValues(null))
    } catch (saveError) {
      const message = await attendanceMutationMessage(saveError, SAVE_FAILURE_MESSAGE, onInvalid)
      if (message !== null) setError(message)
    } finally {
      submitRef.current = false
      setIsSaving(false)
    }
  }

  return (
    <form className="attendance-form-grid" onSubmit={(event) => void handleSubmit(event)} noValidate>
      <AttendanceField id="schedule-name" label="Schedule name">
        <input
          id="schedule-name"
          name="name"
          value={values.name}
          maxLength={100}
          onChange={(event) => setField('name', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="schedule-start" label="Start time">
        <input
          id="schedule-start"
          name="startTime"
          type="time"
          value={values.startTime}
          onChange={(event) => setField('startTime', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="schedule-end" label="End time">
        <input
          id="schedule-end"
          name="endTime"
          type="time"
          value={values.endTime}
          onChange={(event) => setField('endTime', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="schedule-break" label="Break (minutes)">
        <input
          id="schedule-break"
          name="breakMinutes"
          type="number"
          min={0}
          max={480}
          value={values.breakMinutes}
          onChange={(event) => setField('breakMinutes', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="schedule-from" label="Effective from">
        <input
          id="schedule-from"
          name="effectiveFrom"
          type="date"
          value={values.effectiveFrom}
          onChange={(event) => setField('effectiveFrom', event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="schedule-to" label="Effective to">
        <input
          id="schedule-to"
          name="effectiveTo"
          type="date"
          value={values.effectiveTo}
          onChange={(event) => setField('effectiveTo', event.target.value)}
        />
      </AttendanceField>

      <fieldset className="employee-field attendance-days-field">
        <legend>Working days</legend>
        <div className="attendance-day-options">
          {WORKING_DAYS.map((day) => (
            <label key={day}>
              <input
                type="checkbox"
                checked={values.workingDays.includes(day)}
                onChange={() => toggleDay(day)}
              />
              {day}
            </label>
          ))}
        </div>
      </fieldset>

      <fieldset className="employee-field attendance-checkbox-field">
        <legend>Schedule options</legend>
        <label>
          <input
            type="checkbox"
            checked={values.active}
            onChange={(event) => setField('active', event.target.checked)}
          />
          Active
        </label>
        <label>
          <input
            type="checkbox"
            checked={values.overnight}
            onChange={(event) => setField('overnight', event.target.checked)}
          />
          Overnight shift
        </label>
      </fieldset>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Saving...' : item ? 'Update schedule' : 'Create schedule'}
        </button>
      </div>
    </form>
  )
}

interface AssignmentFormValues {
  employeeId: number | ''
  scheduleId: number | ''
  effectiveFrom: string
  effectiveTo: string
}

function assignmentValues(
  assignment: ScheduleAssignmentResponse | null,
): AssignmentFormValues {
  return {
    employeeId: assignment?.employeeId ?? '',
    scheduleId: assignment?.scheduleId ?? '',
    effectiveFrom: assignment?.effectiveFrom ?? '',
    effectiveTo: assignment?.effectiveTo ?? '',
  }
}

interface AssignmentFormProps extends RecordFormProps<ScheduleAssignmentResponse> {
  employees: EmployeePage | null
  schedules: ScheduleResponse[]
}

function AssignmentForm({
  item,
  employees,
  schedules,
  onSaved,
  onInvalid,
}: AssignmentFormProps) {
  const [values, setValues] = useState<AssignmentFormValues>(() => assignmentValues(item))
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  const employeeOptions: Pick<
    Employee,
    'id' | 'employeeCode' | 'firstName' | 'lastName'
  >[] = employees ? [...employees.content] : []

  // Historical assignments may reference inactive employees or employees beyond
  // the first page. Keep the current assignment visible instead of silently
  // submitting a hidden employee id.
  if (item && !employeeOptions.some((candidate) => candidate.id === item.employeeId)) {
    employeeOptions.push({
      id: item.employeeId,
      employeeCode: item.employeeCode,
      firstName: item.employeeName,
      lastName: '',
    })
  }

  function validate(): string {
    if (values.employeeId === '') return 'Employee is required.'
    if (values.scheduleId === '') return 'Schedule is required.'
    if (!/^\d{4}-\d{2}-\d{2}$/.test(values.effectiveFrom)) {
      return 'Effective from date is required.'
    }
    if (
      values.effectiveTo &&
      (/^\d{4}-\d{2}-\d{2}$/.test(values.effectiveTo) === false ||
        values.effectiveTo < values.effectiveFrom)
    ) {
      return 'Effective to date must not be before effective from date.'
    }
    return ''
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    const validationError = validate()
    if (validationError) {
      setError(validationError)
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    const payload: attendanceApi.ScheduleAssignmentRequest = {
      employeeId: Number(values.employeeId),
      scheduleId: Number(values.scheduleId),
      effectiveFrom: values.effectiveFrom,
      effectiveTo: values.effectiveTo || null,
      version: item?.version ?? null,
    }

    try {
      if (item) {
        await attendanceApi.updateAssignment(item.id, payload)
        onSaved('Schedule assignment updated successfully.')
      } else {
        await attendanceApi.createAssignment(payload)
        onSaved('Schedule assigned successfully.')
      }
      setValues(assignmentValues(null))
    } catch (saveError) {
      const message = await attendanceMutationMessage(saveError, SAVE_FAILURE_MESSAGE, onInvalid)
      if (message !== null) setError(message)
    } finally {
      submitRef.current = false
      setIsSaving(false)
    }
  }

  return (
    <form className="attendance-form-grid" onSubmit={(event) => void handleSubmit(event)} noValidate>
      <AttendanceEmployeeSelect
        id="assignment-employee"
        label="Employee"
        employees={employeeOptions}
        value={values.employeeId}
        required
        onChange={(value) =>
          setValues((current) => ({ ...current, employeeId: value }))
        }
      />

      <AttendanceField id="assignment-schedule" label="Schedule">
        <select
          id="assignment-schedule"
          name="scheduleId"
          value={values.scheduleId}
          onChange={(event) =>
            setValues((current) => ({
              ...current,
              scheduleId: event.target.value === '' ? '' : Number(event.target.value),
            }))
          }
          required
        >
          <option value="">Select a schedule</option>
          {schedules.map((schedule) => (
            <option key={schedule.id} value={schedule.id}>
              {schedule.name}
            </option>
          ))}
        </select>
      </AttendanceField>

      <AttendanceField id="assignment-from" label="Effective from">
        <input
          id="assignment-from"
          name="effectiveFrom"
          type="date"
          value={values.effectiveFrom}
          onChange={(event) =>
            setValues((current) => ({ ...current, effectiveFrom: event.target.value }))
          }
          required
        />
      </AttendanceField>

      <AttendanceField id="assignment-to" label="Effective to">
        <input
          id="assignment-to"
          name="effectiveTo"
          type="date"
          value={values.effectiveTo}
          onChange={(event) =>
            setValues((current) => ({ ...current, effectiveTo: event.target.value }))
          }
        />
      </AttendanceField>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Saving...' : item ? 'Update assignment' : 'Assign schedule'}
        </button>
      </div>
    </form>
  )
}

interface PendingDelete {
  type: 'schedule' | 'assignment'
  id: number
  version: number
  label: string
}

export default function ScheduleManagementPage() {
  const navigate = useNavigate()
  const [editingSchedule, setEditingSchedule] = useState<ScheduleResponse | null>(null)
  const [editingAssignment, setEditingAssignment] = useState<ScheduleAssignmentResponse | null>(null)
  const [assignmentEmployeeFilter, setAssignmentEmployeeFilter] = useState<number | ''>('')
  const [pendingDelete, setPendingDelete] = useState<PendingDelete | null>(null)
  const [pageError, setPageError] = useState('')
  const [success, setSuccess] = useState('')
  const [isDeleting, setIsDeleting] = useState(false)
  const deleteRef = useRef(false)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        { page: 0, size: 100, sortBy: 'employeeCode', sortDirection: 'asc' },
        signal,
      ),
    [],
  )

  const loadSchedules = useCallback(
    (signal: AbortSignal) => attendanceApi.listSchedules(signal),
    [],
  )

  const loadAssignments = useCallback(
    (signal: AbortSignal) =>
      attendanceApi.listAssignments(
        assignmentEmployeeFilter === '' ? null : assignmentEmployeeFilter,
        signal,
      ),
    [assignmentEmployeeFilter],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const schedules = useAttendanceLoader(loadSchedules)
  const assignments = useAttendanceLoader(loadAssignments)

  function handleSaved(message: string) {
    setSuccess(message)
    setPageError('')
    setEditingSchedule(null)
    setEditingAssignment(null)
    void schedules.reload()
    void assignments.reload()
  }

  async function confirmDelete() {
    if (!pendingDelete || deleteRef.current) return

    deleteRef.current = true
    setIsDeleting(true)
    setPageError('')

    try {
      if (pendingDelete.type === 'schedule') {
        await attendanceApi.deleteSchedule(pendingDelete.id, pendingDelete.version)
        setSuccess('Schedule deleted successfully.')
        setEditingSchedule(null)
        await schedules.reload()
      } else {
        await attendanceApi.deleteAssignment(pendingDelete.id, pendingDelete.version)
        setSuccess('Schedule assignment deleted successfully.')
        setEditingAssignment(null)
        await assignments.reload()
      }
      setPendingDelete(null)
    } catch (deleteError) {
      const message = await attendanceMutationMessage(
        deleteError,
        DELETE_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      deleteRef.current = false
      setIsDeleting(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Schedules and assignments"
      subtitle="Create work schedules, assign them to employees, and manage effective date ranges."
      eyebrow="ATTENDANCE MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title={editingSchedule ? 'Edit schedule' : 'Create schedule'}
        description="Working days use three-letter codes and are stored in weekday order."
      >
        <ScheduleForm
          key={editingSchedule ? `schedule-${editingSchedule.id}-${editingSchedule.version}` : 'schedule-new'}
          item={editingSchedule}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
        {editingSchedule && (
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() => setEditingSchedule(null)}
          >
            Cancel schedule edit
          </button>
        )}
      </AttendancePanel>

      <AttendancePanel title="Configured schedules">
        <AttendanceState
          isLoading={schedules.isLoading}
          error={schedules.error}
          empty={(schedules.data?.length ?? 0) === 0}
          loadingLabel="Loading schedules..."
          emptyLabel="No schedules have been created yet."
        >
          <div className="employee-table-wrap">
            <table className="employee-table attendance-table">
              <thead>
                <tr>
                  <th scope="col">Name</th>
                  <th scope="col">Times</th>
                  <th scope="col">Working days</th>
                  <th scope="col">Effective</th>
                  <th scope="col">Version</th>
                  <th scope="col">Actions</th>
                </tr>
              </thead>
              <tbody>
                {(schedules.data ?? []).map((schedule) => (
                  <tr key={schedule.id}>
                    <td data-label="Name">
                      <strong>{schedule.name}</strong>
                      <span className="attendance-cell-note">
                        {schedule.active ? 'Active' : 'Inactive'}
                        {schedule.overnight ? ' · Overnight' : ''}
                      </span>
                    </td>
                    <td data-label="Times">
                      {schedule.startTime.slice(0, 5)}–{schedule.endTime.slice(0, 5)} · {schedule.breakMinutes}m break
                    </td>
                    <td data-label="Working days">{schedule.workingDays}</td>
                    <td data-label="Effective">
                      {formatDate(schedule.effectiveFrom)} – {formatDate(schedule.effectiveTo)}
                    </td>
                    <td data-label="Version">{schedule.version}</td>
                    <td data-label="Actions">
                      <div className="employee-row-actions">
                        <button
                          type="button"
                          className="employee-secondary-button"
                          onClick={() => {
                            setEditingSchedule(schedule)
                            setPageError('')
                          }}
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="employee-danger-button"
                          onClick={() =>
                            setPendingDelete({
                              type: 'schedule',
                              id: schedule.id,
                              version: schedule.version,
                              label: schedule.name,
                            })
                          }
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </AttendanceState>
      </AttendancePanel>

      <AttendancePanel
        title={editingAssignment ? 'Edit assignment' : 'Assign a schedule'}
        description="Overlapping assignments and conflicting attendance records are rejected by the server."
      >
        <AssignmentForm
          key={editingAssignment ? `assignment-${editingAssignment.id}-${editingAssignment.version}` : 'assignment-new'}
          item={editingAssignment}
          employees={employees.data}
          schedules={schedules.data ?? []}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
        {editingAssignment && (
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() => setEditingAssignment(null)}
          >
            Cancel assignment edit
          </button>
        )}
      </AttendancePanel>

      <AttendancePanel title="Employee assignments">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceEmployeeSelect
            id="assignment-filter-employee"
            label="Filter by employee"
            employees={employees.data?.content ?? []}
            value={assignmentEmployeeFilter}
            placeholder="All employees"
            onChange={(value) => setAssignmentEmployeeFilter(value)}
          />
        </div>
        <AttendanceState
          isLoading={assignments.isLoading}
          error={assignments.error}
          empty={(assignments.data?.length ?? 0) === 0}
          loadingLabel="Loading assignments..."
          emptyLabel="No schedule assignments match this filter."
        >
          <div className="employee-table-wrap">
            <table className="employee-table attendance-table">
              <thead>
                <tr>
                  <th scope="col">Employee</th>
                  <th scope="col">Schedule</th>
                  <th scope="col">Effective</th>
                  <th scope="col">Version</th>
                  <th scope="col">Actions</th>
                </tr>
              </thead>
              <tbody>
                {(assignments.data ?? []).map((assignment) => (
                  <tr key={assignment.id}>
                    <td data-label="Employee">
                      <strong>{assignment.employeeName}</strong>
                      <span className="attendance-cell-note">{assignment.employeeCode}</span>
                    </td>
                    <td data-label="Schedule">{assignment.scheduleName}</td>
                    <td data-label="Effective">
                      {formatDate(assignment.effectiveFrom)} – {formatDate(assignment.effectiveTo)}
                    </td>
                    <td data-label="Version">{assignment.version}</td>
                    <td data-label="Actions">
                      <div className="employee-row-actions">
                        <button
                          type="button"
                          className="employee-secondary-button"
                          onClick={() => {
                            setEditingAssignment(assignment)
                            setPageError('')
                          }}
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className="employee-danger-button"
                          onClick={() =>
                            setPendingDelete({
                              type: 'assignment',
                              id: assignment.id,
                              version: assignment.version,
                              label: `${assignment.employeeName} — ${assignment.scheduleName}`,
                            })
                          }
                        >
                          Delete
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </AttendanceState>
      </AttendancePanel>

      {pendingDelete && (
        <AttendanceConfirmDialog
          title={pendingDelete.type === 'schedule' ? 'Delete schedule' : 'Remove assignment'}
          message={`This will permanently ${pendingDelete.type === 'schedule' ? 'delete' : 'remove'} "${pendingDelete.label}". This action cannot be undone.`}
          confirmLabel={pendingDelete.type === 'schedule' ? 'Delete schedule' : 'Remove assignment'}
          busy={isDeleting}
          onCancel={() => setPendingDelete(null)}
          onConfirm={() => void confirmDelete()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}
