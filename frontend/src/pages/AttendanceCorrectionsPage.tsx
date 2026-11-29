import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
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
  AuditRecordResponse,
  CorrectionResponse,
  DailyAttendanceResponse,
  AttendanceStatus,
} from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import {
  formatInstant,
  isAbortError,
  parseUtcDateTimeLocal,
  statusBadgeClass,
  toUtcDateTimeLocal,
  todayIsoDate,
} from '../utils/attendanceUi'

const SAVE_FAILURE_MESSAGE = 'Unable to save the attendance record. Please try again.'

function statusLabel(status: string): string {
  return status.replaceAll('_', ' ').toLowerCase().replace(/^./, (letter) => letter.toUpperCase())
}

interface CorrectionFormProps {
  record: DailyAttendanceResponse | null
  onSaved: (message: string) => void
  onInvalid: () => void
}

function CorrectionForm({ record, onSaved, onInvalid }: CorrectionFormProps) {
  const [dailyAttendanceId, setDailyAttendanceId] = useState(
    record ? String(record.id) : '',
  )
  const [expectedVersion, setExpectedVersion] = useState(
    record ? String(record.version) : '',
  )
  const [reason, setReason] = useState('')
  const [correctedStatus, setCorrectedStatus] = useState<AttendanceStatus>(
    record?.status ?? 'PRESENT',
  )
  const [correctedCheckIn, setCorrectedCheckIn] = useState(
    toUtcDateTimeLocal(record?.firstCheckIn ?? null),
  )
  const [correctedCheckOut, setCorrectedCheckOut] = useState(
    toUtcDateTimeLocal(record?.lastCheckOut ?? null),
  )
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    const dailyId = Number(dailyAttendanceId)
    const version = Number(expectedVersion)
    if (!Number.isInteger(dailyId) || dailyId <= 0) {
      setError('Load a daily record before applying a correction.')
      return
    }
    if (!Number.isInteger(version) || version < 0) {
      setError('Expected version is required.')
      return
    }
    if (reason.trim().length === 0) {
      setError('A correction reason is required.')
      return
    }
    if (correctedCheckIn && parseUtcDateTimeLocal(correctedCheckIn) === null) {
      setError('Corrected check-in must be a valid time.')
      return
    }
    if (correctedCheckOut && parseUtcDateTimeLocal(correctedCheckOut) === null) {
      setError('Corrected check-out must be a valid time.')
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    const payload: attendanceApi.CorrectionRequest = {
      dailyAttendanceId: dailyId,
      reason: reason.trim(),
      correctedStatus,
      correctedCheckIn: parseUtcDateTimeLocal(correctedCheckIn),
      correctedCheckOut: parseUtcDateTimeLocal(correctedCheckOut),
      expectedVersion: version,
    }

    try {
      await attendanceApi.createCorrection(payload)
      onSaved('Correction applied successfully.')
      setDailyAttendanceId('')
      setExpectedVersion('')
      setCorrectedStatus('PRESENT')
      setCorrectedCheckIn('')
      setCorrectedCheckOut('')
      setReason('')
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
      <AttendanceField id="correction-daily-id" label="Daily attendance ID">
        <input
          id="correction-daily-id"
          name="dailyAttendanceId"
          type="number"
          min={1}
          value={dailyAttendanceId}
          onChange={(event) => setDailyAttendanceId(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="correction-version" label="Expected version">
        <input
          id="correction-version"
          name="expectedVersion"
          type="number"
          min={0}
          value={expectedVersion}
          onChange={(event) => setExpectedVersion(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="correction-status" label="Corrected status">
        <select
          id="correction-status"
          name="correctedStatus"
          value={correctedStatus}
          onChange={(event) => setCorrectedStatus(event.target.value as AttendanceStatus)}
          required
        >
          {attendanceApi.ATTENDANCE_STATUSES.map((status) => (
            <option key={status} value={status}>
              {statusLabel(status)}
            </option>
          ))}
        </select>
      </AttendanceField>

      <AttendanceField
        id="correction-check-in"
        label="Corrected check-in"
        hint="Times are shown in UTC."
      >
        <input
          id="correction-check-in"
          name="correctedCheckIn"
          type="datetime-local"
          value={correctedCheckIn}
          onChange={(event) => setCorrectedCheckIn(event.target.value)}
        />
      </AttendanceField>

      <AttendanceField
        id="correction-check-out"
        label="Corrected check-out"
        hint="Times are shown in UTC."
      >
        <input
          id="correction-check-out"
          name="correctedCheckOut"
          type="datetime-local"
          value={correctedCheckOut}
          onChange={(event) => setCorrectedCheckOut(event.target.value)}
        />
      </AttendanceField>

      <AttendanceField id="correction-reason" label="Reason">
        <textarea
          id="correction-reason"
          name="reason"
          value={reason}
          maxLength={500}
          rows={3}
          onChange={(event) => setReason(event.target.value)}
          required
        />
      </AttendanceField>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Applying...' : 'Apply correction'}
        </button>
      </div>
    </form>
  )
}

export default function AttendanceCorrectionsPage() {
  const navigate = useNavigate()
  const [lookupEmployeeId, setLookupEmployeeId] = useState<number | ''>('')
  const [lookupDate, setLookupDate] = useState(todayIsoDate)
  const [lookupRecord, setLookupRecord] = useState<DailyAttendanceResponse | null>(null)
  const [lookupError, setLookupError] = useState('')
  const [isLookingUp, setIsLookingUp] = useState(false)
  const [correctionFilterId, setCorrectionFilterId] = useState('')
  const [correctionPage, setCorrectionPage] = useState(0)
  const [auditEntityType, setAuditEntityType] = useState('')
  const [auditPage, setAuditPage] = useState(0)
  const [success, setSuccess] = useState('')
  const lookupRef = useRef(false)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        { page: 0, size: 100, sortBy: 'employeeCode', sortDirection: 'asc' },
        signal,
      ),
    [],
  )

  const loadCorrections = useCallback(
    (signal: AbortSignal): Promise<attendanceApi.PageResponse<CorrectionResponse>> =>
      attendanceApi.listCorrections(
        {
          page: correctionPage,
          size: 20,
          dailyAttendanceId: correctionFilterId ? Number(correctionFilterId) : null,
        },
        signal,
      ),
    [correctionFilterId, correctionPage],
  )

  const loadAudit = useCallback(
    (signal: AbortSignal): Promise<attendanceApi.PageResponse<AuditRecordResponse>> =>
      attendanceApi.listAuditRecords(
        { page: auditPage, size: 20, entityType: auditEntityType || null },
        signal,
      ),
    [auditEntityType, auditPage],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const corrections = useAttendanceLoader(loadCorrections)
  const audit = useAttendanceLoader(loadAudit)

  async function handleLookup() {
    if (lookupRef.current) return
    if (lookupEmployeeId === '') {
      setLookupError('Select an employee before loading a record.')
      return
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(lookupDate)) {
      setLookupError('Select a valid work date.')
      return
    }

    lookupRef.current = true
    setIsLookingUp(true)
    setLookupError('')

    try {
      const record = await attendanceApi.getDailyRecord(lookupEmployeeId, lookupDate)
      setLookupRecord(record)
      setCorrectionFilterId(String(record.id))
    } catch (error) {
      if (isAbortError(error)) return
      const message = await attendanceMutationMessage(
        error,
        'Unable to load the daily attendance record. Please try again.',
        () => navigate('/', { replace: true }),
      )
      if (message !== null) {
        setLookupError(message)
        setLookupRecord(null)
      }
    } finally {
      lookupRef.current = false
      setIsLookingUp(false)
    }
  }

  function handleSaved(message: string) {
    setSuccess(message)
    void corrections.reload()
    void audit.reload()
  }

  return (
    <EmployeeWorkspaceLayout
      title="Corrections and audit"
      subtitle="Load a daily record, apply a version-checked correction, and review the append-only audit trail."
      eyebrow="ATTENDANCE MANAGEMENT"
      success={success}
    >
      <AttendancePanel
        title="Load daily record"
        description="Corrections are version-checked. Reload the record if it changed."
      >
        <div className="attendance-filter-grid">
          <AttendanceEmployeeSelect
            id="correction-lookup-employee"
            label="Employee"
            employees={employees.data?.content ?? []}
            truncated={(employees.data?.totalElements ?? 0) > (employees.data?.content.length ?? 0)}
            value={lookupEmployeeId}
            required
            onChange={(value) => {
              setLookupEmployeeId(value)
              setLookupRecord(null)
            }}
          />
          <AttendanceField id="correction-lookup-date" label="Work date">
            <input
              id="correction-lookup-date"
              name="lookupDate"
              type="date"
              value={lookupDate}
              onChange={(event) => {
                setLookupDate(event.target.value)
                setLookupRecord(null)
              }}
              required
            />
          </AttendanceField>
          <div className="attendance-inline-action">
            <button
              type="button"
              className="employee-secondary-button"
              onClick={() => void handleLookup()}
              disabled={isLookingUp}
            >
              {isLookingUp ? 'Loading...' : 'Load record'}
            </button>
          </div>
        </div>
        {lookupError && (
          <p className="employee-error" role="alert">
            {lookupError}
          </p>
        )}
        {lookupRecord && (
          <div className="attendance-detail-grid attendance-record-summary">
            <div className="attendance-detail-row">
              <dt>Record</dt>
              <dd>#{lookupRecord.id}</dd>
            </div>
            <div className="attendance-detail-row">
              <dt>Status</dt>
              <dd>
                <span className={statusBadgeClass(lookupRecord.status)}>
                  {statusLabel(lookupRecord.status)}
                </span>
              </dd>
            </div>
            <div className="attendance-detail-row">
              <dt>Version</dt>
              <dd>{lookupRecord.version}</dd>
            </div>
            <div className="attendance-detail-row">
              <dt>Worked</dt>
              <dd>{lookupRecord.workedMinutes}m</dd>
            </div>
            <div className="attendance-detail-row">
              <dt>Check-in</dt>
              <dd>{formatInstant(lookupRecord.firstCheckIn)}</dd>
            </div>
            <div className="attendance-detail-row">
              <dt>Check-out</dt>
              <dd>{formatInstant(lookupRecord.lastCheckOut)}</dd>
            </div>
          </div>
        )}
      </AttendancePanel>

      <AttendancePanel
        title="Apply correction"
        description="Corrections apply immediately and preserve the previous values in the audit trail."
      >
        <CorrectionForm
          key={lookupRecord ? `correction-${lookupRecord.id}-${lookupRecord.version}` : 'correction-new'}
          record={lookupRecord}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
      </AttendancePanel>

      <AttendancePanel title="Correction history">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceField id="correction-filter-id" label="Daily attendance ID">
            <input
              id="correction-filter-id"
              name="dailyAttendanceId"
              type="number"
              min={1}
              value={correctionFilterId}
              onChange={(event) => {
                setCorrectionFilterId(event.target.value)
                setCorrectionPage(0)
              }}
            />
          </AttendanceField>
        </div>
        <AttendanceState
          isLoading={corrections.isLoading}
          error={corrections.error}
          empty={(corrections.data?.content.length ?? 0) === 0}
          loadingLabel="Loading corrections..."
          emptyLabel="No corrections match this filter."
        >
          {corrections.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table">
                  <thead>
                    <tr>
                      <th scope="col">Record</th>
                      <th scope="col">Status change</th>
                      <th scope="col">Reason</th>
                      <th scope="col">Actor</th>
                      <th scope="col">Corrected at</th>
                    </tr>
                  </thead>
                  <tbody>
                    {corrections.data.content.map((correction) => (
                      <tr key={correction.id}>
                        <td data-label="Record">
                          #{correction.dailyAttendanceId}
                          <span className="attendance-cell-note">Employee #{correction.employeeId}</span>
                        </td>
                        <td data-label="Status change">
                          {statusLabel(correction.previousStatus)} →{' '}
                          <span className={statusBadgeClass(correction.correctedStatus)}>
                            {statusLabel(correction.correctedStatus)}
                          </span>
                        </td>
                        <td data-label="Reason">{correction.reason}</td>
                        <td data-label="Actor">{correction.actor}</td>
                        <td data-label="Corrected at">{formatInstant(correction.correctedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <AttendancePagination
                page={corrections.data.page}
                size={corrections.data.size}
                totalElements={corrections.data.totalElements}
                totalPages={corrections.data.totalPages}
                label="corrections"
                onPageChange={setCorrectionPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      <AttendancePanel title="Audit trail">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceField id="audit-entity-type" label="Entity type">
            <input
              id="audit-entity-type"
              name="entityType"
              value={auditEntityType}
              maxLength={100}
              placeholder="e.g. LEAVE_REQUEST"
              onChange={(event) => {
                setAuditEntityType(event.target.value)
                setAuditPage(0)
              }}
            />
          </AttendanceField>
        </div>
        <AttendanceState
          isLoading={audit.isLoading}
          error={audit.error}
          empty={(audit.data?.content.length ?? 0) === 0}
          loadingLabel="Loading audit records..."
          emptyLabel="No audit records match this filter."
        >
          {audit.data && (
            <>
              <ul className="attendance-activity-list">
                {audit.data.content.map((record) => (
                  <li key={record.id}>
                    <div>
                      <strong>{record.action.replaceAll('_', ' ')}</strong>
                      <span>
                        {record.entityType} #{record.entityId}
                      </span>
                    </div>
                    <div>
                      <span>{record.actor}</span>
                      <time>{formatInstant(record.occurredAt)}</time>
                    </div>
                  </li>
                ))}
              </ul>
              <AttendancePagination
                page={audit.data.page}
                size={audit.data.size}
                totalElements={audit.data.totalElements}
                totalPages={audit.data.totalPages}
                label="audit records"
                onPageChange={setAuditPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}
