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
  LeaveRequestResponse,
  LeaveStatus,
  LeaveTypeResponse,
} from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import { formatDate, statusBadgeClass } from '../utils/attendanceUi'

const SAVE_FAILURE_MESSAGE = 'Unable to save the attendance record. Please try again.'
const DECISION_FAILURE_MESSAGE = 'Unable to update the leave request. Please try again.'

interface LeaveTypeFormProps {
  item: LeaveTypeResponse | null
  onSaved: (message: string) => void
  onInvalid: () => void
}

function LeaveTypeForm({ item, onSaved, onInvalid }: LeaveTypeFormProps) {
  const [name, setName] = useState(item?.name ?? '')
  const [paid, setPaid] = useState(item?.paid ?? true)
  const [active, setActive] = useState(item?.active ?? true)
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    if (name.trim().length === 0) {
      setError('Name is required.')
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    const payload: attendanceApi.LeaveTypeRequest = {
      name: name.trim(),
      paid,
      active,
      version: item?.version ?? null,
    }

    try {
      if (item) {
        await attendanceApi.updateLeaveType(item.id, payload)
        onSaved('Leave type updated successfully.')
      } else {
        await attendanceApi.createLeaveType(payload)
        onSaved('Leave type created successfully.')
      }
      setName('')
      setPaid(true)
      setActive(true)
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
      <AttendanceField id="leave-type-name" label="Leave type name">
        <input
          id="leave-type-name"
          name="name"
          value={name}
          maxLength={100}
          onChange={(event) => setName(event.target.value)}
          required
        />
      </AttendanceField>

      <fieldset className="employee-field attendance-checkbox-field">
        <legend>Leave type options</legend>
        <label>
          <input
            type="checkbox"
            checked={paid}
            onChange={(event) => setPaid(event.target.checked)}
          />
          Paid leave
        </label>
        <label>
          <input
            type="checkbox"
            checked={active}
            onChange={(event) => setActive(event.target.checked)}
          />
          Active
        </label>
      </fieldset>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Saving...' : item ? 'Update leave type' : 'Create leave type'}
        </button>
      </div>
    </form>
  )
}

interface LeaveRequestFormProps {
  item: null
  employees: EmployeePage | null
  leaveTypes: LeaveTypeResponse[]
  onSaved: (message: string) => void
  onInvalid: () => void
}

function LeaveRequestForm({
  employees,
  leaveTypes,
  onSaved,
  onInvalid,
}: LeaveRequestFormProps) {
  const [employeeId, setEmployeeId] = useState<number | ''>('')
  const [leaveTypeId, setLeaveTypeId] = useState<number | ''>('')
  const [startDate, setStartDate] = useState('')
  const [endDate, setEndDate] = useState('')
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  const activeLeaveTypes = leaveTypes.filter((type) => type.active)
  const employeeOptions = employees ? employees.content : []

  function validate(): string {
    if (employeeId === '') return 'Employee is required.'
    if (leaveTypeId === '') return 'Leave type is required.'
    if (!/^\d{4}-\d{2}-\d{2}$/.test(startDate) || !/^\d{4}-\d{2}-\d{2}$/.test(endDate)) {
      return 'Leave dates are required.'
    }
    if (endDate < startDate) return 'End date must not be before start date.'
    if (reason.trim().length === 0) return 'Reason is required.'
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

    const payload: attendanceApi.LeaveRequestCreate = {
      employeeId: Number(employeeId),
      leaveTypeId: Number(leaveTypeId),
      startDate,
      endDate,
      reason: reason.trim(),
    }

    try {
      await attendanceApi.createLeaveRequest(payload)
      onSaved('Leave request created successfully.')
      setEmployeeId('')
      setLeaveTypeId('')
      setStartDate('')
      setEndDate('')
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
      <AttendanceEmployeeSelect
        id="leave-request-employee"
        label="Employee"
        employees={employeeOptions}
        truncated={employees ? employees.totalElements > employees.content.length : false}
        value={employeeId}
        required
        onChange={setEmployeeId}
      />

      <AttendanceField id="leave-request-type" label="Leave type">
        <select
          id="leave-request-type"
          name="leaveTypeId"
          value={leaveTypeId}
          onChange={(event) =>
            setLeaveTypeId(event.target.value === '' ? '' : Number(event.target.value))
          }
          required
        >
          <option value="">Select a leave type</option>
          {activeLeaveTypes.map((type) => (
            <option key={type.id} value={type.id}>
              {type.name} {type.paid ? '(paid)' : '(unpaid)'}
            </option>
          ))}
        </select>
      </AttendanceField>

      <AttendanceField id="leave-request-start" label="Start date">
        <input
          id="leave-request-start"
          name="startDate"
          type="date"
          value={startDate}
          onChange={(event) => setStartDate(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="leave-request-end" label="End date">
        <input
          id="leave-request-end"
          name="endDate"
          type="date"
          value={endDate}
          onChange={(event) => setEndDate(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="leave-request-reason" label="Reason">
        <textarea
          id="leave-request-reason"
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
          {isSaving ? 'Submitting...' : 'Create leave request'}
        </button>
      </div>
    </form>
  )
}

interface PendingDecision {
  request: LeaveRequestResponse
  action: 'approve' | 'reject' | 'cancel'
}

export default function LeaveManagementPage() {
  const navigate = useNavigate()
  const [editingLeaveType, setEditingLeaveType] = useState<LeaveTypeResponse | null>(null)
  const [employeeFilter, setEmployeeFilter] = useState<number | ''>('')
  const [statusFilter, setStatusFilter] = useState<LeaveStatus | ''>('')
  const [page, setPage] = useState(0)
  const [size] = useState(20)
  const [pendingDecision, setPendingDecision] = useState<PendingDecision | null>(null)
  const [pendingTypeToggle, setPendingTypeToggle] = useState<LeaveTypeResponse | null>(null)
  const [pageError, setPageError] = useState('')
  const [success, setSuccess] = useState('')
  const [isProcessing, setIsProcessing] = useState(false)
  const processRef = useRef(false)

  const loadEmployees = useCallback(
    (signal: AbortSignal): Promise<EmployeePage> =>
      listEmployees(
        { page: 0, size: 100, sortBy: 'employeeCode', sortDirection: 'asc' },
        signal,
      ),
    [],
  )

  const loadLeaveTypes = useCallback(
    (signal: AbortSignal) => attendanceApi.listLeaveTypes(signal),
    [],
  )

  const loadRequests = useCallback(
    (signal: AbortSignal) =>
      attendanceApi.listLeaveRequests(
        {
          page,
          size,
          employeeId: employeeFilter === '' ? null : employeeFilter,
          status: statusFilter === '' ? null : statusFilter,
        },
        signal,
      ),
    [employeeFilter, page, size, statusFilter],
  )

  const employees = useAttendanceLoader(loadEmployees)
  const leaveTypes = useAttendanceLoader(loadLeaveTypes)
  const requests = useAttendanceLoader(loadRequests)

  function handleSaved(message: string) {
    setSuccess(message)
    setPageError('')
    setEditingLeaveType(null)
    void leaveTypes.reload()
    void requests.reload()
  }

  async function confirmDecision() {
    if (!pendingDecision || processRef.current) return

    processRef.current = true
    setIsProcessing(true)
    setPageError('')

    try {
      const { request, action } = pendingDecision
      if (action === 'approve') {
        await attendanceApi.approveLeaveRequest(request.id, request.version)
      } else if (action === 'reject') {
        await attendanceApi.rejectLeaveRequest(request.id, request.version)
      } else {
        await attendanceApi.cancelLeaveRequest(request.id, request.version)
      }
      setSuccess(`Leave request ${action}d successfully.`)
      setPendingDecision(null)
      await requests.reload()
    } catch (decisionError) {
      const message = await attendanceMutationMessage(
        decisionError,
        DECISION_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      processRef.current = false
      setIsProcessing(false)
    }
  }

  async function confirmTypeToggle() {
    if (!pendingTypeToggle || processRef.current) return

    processRef.current = true
    setIsProcessing(true)
    setPageError('')

    try {
      const type = pendingTypeToggle
      await attendanceApi.updateLeaveType(type.id, {
        name: type.name,
        paid: type.paid,
        active: !type.active,
        version: type.version,
      })
      setSuccess(type.active ? 'Leave type deactivated.' : 'Leave type activated.')
      setPendingTypeToggle(null)
      await leaveTypes.reload()
    } catch (saveError) {
      const message = await attendanceMutationMessage(
        saveError,
        SAVE_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      processRef.current = false
      setIsProcessing(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Leave management"
      subtitle="Maintain leave types, create requests, and approve or reject pending leave."
      eyebrow="ATTENDANCE MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title={editingLeaveType ? 'Edit leave type' : 'Create leave type'}
        description="Leave types cannot be deleted; inactive types are hidden from new requests."
      >
        <LeaveTypeForm
          key={editingLeaveType ? `type-${editingLeaveType.id}-${editingLeaveType.version}` : 'type-new'}
          item={editingLeaveType}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
        {editingLeaveType && (
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() => setEditingLeaveType(null)}
          >
            Cancel leave type edit
          </button>
        )}
      </AttendancePanel>

      <AttendancePanel title="Leave types">
        <AttendanceState
          isLoading={leaveTypes.isLoading}
          error={leaveTypes.error}
          empty={(leaveTypes.data?.length ?? 0) === 0}
          loadingLabel="Loading leave types..."
          emptyLabel="No leave types have been created yet."
        >
          <div className="employee-table-wrap">
            <table className="employee-table attendance-table leave-types-table">
              <thead>
                <tr>
                  <th scope="col">Name</th>
                  <th scope="col">Paid</th>
                  <th scope="col">Status</th>
                  <th scope="col">Version</th>
                  <th scope="col">Actions</th>
                </tr>
              </thead>
              <tbody>
                {(leaveTypes.data ?? []).map((type) => (
                  <tr key={type.id}>
                    <td data-label="Name">
                      <strong>{type.name}</strong>
                    </td>
                    <td data-label="Paid">{type.paid ? 'Yes' : 'No'}</td>
                    <td data-label="Status">
                      <span className={statusBadgeClass(type.active ? 'ACTIVE' : 'INACTIVE')}>
                        {type.active ? 'Active' : 'Inactive'}
                      </span>
                    </td>
                    <td data-label="Version">{type.version}</td>
                    <td data-label="Actions">
                      <div className="employee-row-actions">
                        <button
                          type="button"
                          className="employee-secondary-button"
                          onClick={() => setEditingLeaveType(type)}
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          className={type.active ? 'employee-danger-button' : 'employee-secondary-button'}
                          onClick={() => setPendingTypeToggle(type)}
                          disabled={isProcessing}
                        >
                          {type.active ? 'Deactivate' : 'Activate'}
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

      <AttendancePanel title="Create leave request">
        <LeaveRequestForm
          employees={employees.data}
          leaveTypes={leaveTypes.data ?? []}
          item={null}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
      </AttendancePanel>

      <AttendancePanel title="Leave requests">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceEmployeeSelect
            id="leave-filter-employee"
            label="Filter by employee"
            employees={employees.data?.content ?? []}
            truncated={(employees.data?.totalElements ?? 0) > (employees.data?.content.length ?? 0)}
            value={employeeFilter}
            placeholder="All employees"
            onChange={(value) => {
              setEmployeeFilter(value)
              setPage(0)
            }}
          />
          <AttendanceField id="leave-filter-status" label="Status">
            <select
              id="leave-filter-status"
              name="status"
              value={statusFilter}
              onChange={(event) => {
                setStatusFilter(event.target.value as LeaveStatus | '')
                setPage(0)
              }}
            >
              <option value="">All statuses</option>
              {attendanceApi.LEAVE_STATUSES.map((status) => (
                <option key={status} value={status}>
                  {status}
                </option>
              ))}
            </select>
          </AttendanceField>
        </div>

        <AttendanceState
          isLoading={requests.isLoading}
          error={requests.error}
          empty={(requests.data?.content.length ?? 0) === 0}
          loadingLabel="Loading leave requests..."
          emptyLabel="No leave requests match these filters."
        >
          {requests.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table leave-requests-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Leave type</th>
                      <th scope="col">Dates</th>
                      <th scope="col">Reason</th>
                      <th scope="col">Status</th>
                      <th scope="col">Version</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {requests.data.content.map((request) => (
                      <tr key={request.id}>
                        <td data-label="Employee">
                          <strong>{request.employeeName}</strong>
                          <span className="attendance-cell-note">{request.employeeCode}</span>
                        </td>
                        <td data-label="Leave type">
                          {request.leaveTypeName}
                          <span className="attendance-cell-note">
                            {request.paid ? 'Paid' : 'Unpaid'}
                          </span>
                        </td>
                        <td data-label="Dates">
                          {formatDate(request.startDate)} – {formatDate(request.endDate)}
                        </td>
                        <td data-label="Reason">{request.reason}</td>
                        <td data-label="Status">
                          <span className={statusBadgeClass(request.status)}>{request.status}</span>
                        </td>
                        <td data-label="Version">{request.version}</td>
                        <td data-label="Actions">
                          {request.status === 'PENDING' ? (
                            <div className="employee-row-actions">
                              <button
                                type="button"
                                className="employee-primary-button"
                                onClick={() =>
                                  setPendingDecision({ request, action: 'approve' })
                                }
                                disabled={isProcessing}
                              >
                                Approve
                              </button>
                              <button
                                type="button"
                                className="employee-danger-button"
                                onClick={() =>
                                  setPendingDecision({ request, action: 'reject' })
                                }
                                disabled={isProcessing}
                              >
                                Reject
                              </button>
                              <button
                                type="button"
                                className="employee-secondary-button"
                                onClick={() =>
                                  setPendingDecision({ request, action: 'cancel' })
                                }
                                disabled={isProcessing}
                              >
                                Cancel request
                              </button>
                            </div>
                          ) : (
                            <span>—</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <AttendancePagination
                page={requests.data.page}
                size={requests.data.size}
                totalElements={requests.data.totalElements}
                totalPages={requests.data.totalPages}
                label="leave requests"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      {pendingDecision && (
        <AttendanceConfirmDialog
          title={`${pendingDecision.action} leave request`}
          message={`${pendingDecision.action === 'approve' ? 'Approve' : pendingDecision.action === 'reject' ? 'Reject' : 'Cancel'} the leave request for ${pendingDecision.request.employeeName}?`}
          confirmLabel={
            pendingDecision.action === 'approve'
              ? 'Approve'
              : pendingDecision.action === 'reject'
                ? 'Reject'
                : 'Cancel request'
          }
          busy={isProcessing}
          onCancel={() => setPendingDecision(null)}
          onConfirm={() => void confirmDecision()}
        />
      )}

      {pendingTypeToggle && (
        <AttendanceConfirmDialog
          title={pendingTypeToggle.active ? 'Deactivate leave type' : 'Activate leave type'}
          message={`Change the status of "${pendingTypeToggle.name}"? Existing requests remain in history.`}
          confirmLabel={pendingTypeToggle.active ? 'Deactivate' : 'Activate'}
          busy={isProcessing}
          onCancel={() => setPendingTypeToggle(null)}
          onConfirm={() => void confirmTypeToggle()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}
