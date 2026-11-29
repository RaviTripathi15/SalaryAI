import type { ReactNode } from 'react'
import type { Employee } from '../api/employeeApi'
import { pageSummary } from '../utils/attendanceUi'

interface AttendancePanelProps {
  title: string
  description?: string
  actions?: ReactNode
  children: ReactNode
}

export function AttendancePanel({
  title,
  description,
  actions,
  children,
}: AttendancePanelProps) {
  return (
    <section className="attendance-panel" aria-label={title}>
      <div className="attendance-panel-header">
        <div>
          <h2>{title}</h2>
          {description && <p>{description}</p>}
        </div>
        {actions && <div className="attendance-panel-actions">{actions}</div>}
      </div>
      {children}
    </section>
  )
}

interface AttendanceStateProps {
  isLoading: boolean
  error: string
  empty?: boolean
  loadingLabel?: string
  emptyLabel?: string
  children: ReactNode
}

export function AttendanceState({
  isLoading,
  error,
  empty = false,
  loadingLabel = 'Loading attendance information...',
  emptyLabel = 'No records found.',
  children,
}: AttendanceStateProps) {
  if (isLoading) {
    return (
      <p className="employee-loading" role="status">
        {loadingLabel}
      </p>
    )
  }

  if (error) {
    return (
      <p className="employee-error" role="alert">
        {error}
      </p>
    )
  }

  if (empty) {
    return <p className="employee-empty-state">{emptyLabel}</p>
  }

  return children
}

interface AttendanceFieldProps {
  id: string
  label: string
  children: ReactNode
  hint?: string
}

export function AttendanceField({ id, label, children, hint }: AttendanceFieldProps) {
  return (
    <div className="employee-field">
      <label htmlFor={id}>{label}</label>
      {children}
      {hint && <p className="attendance-field-hint">{hint}</p>}
    </div>
  )
}

interface AttendanceEmployeeSelectProps {
  id: string
  label: string
  employees: Pick<Employee, 'id' | 'employeeCode' | 'firstName' | 'lastName'>[]
  value: number | ''
  onChange: (value: number | '') => void
  required?: boolean
  disabled?: boolean
  placeholder?: string
  truncated?: boolean
}

export function AttendanceEmployeeSelect({
  id,
  label,
  employees,
  value,
  onChange,
  required = false,
  disabled = false,
  placeholder = 'Select an employee',
  truncated = false,
}: AttendanceEmployeeSelectProps) {
  return (
    <AttendanceField
      id={id}
      label={label}
      hint={truncated ? 'Showing the first 100 employees.' : undefined}
    >
      <select
        id={id}
        name={id}
        value={value}
        required={required}
        disabled={disabled}
        onChange={(event) => {
          const next = event.target.value
          onChange(next === '' ? '' : Number(next))
        }}
      >
        <option value="">{placeholder}</option>
        {employees.map((employee) => (
          <option key={employee.id} value={employee.id}>
            {[employee.firstName, employee.lastName].filter(Boolean).join(' ')} ({employee.employeeCode})
          </option>
        ))}
      </select>
    </AttendanceField>
  )
}

interface AttendancePaginationProps {
  page: number
  size: number
  totalElements: number
  totalPages: number
  label: string
  disabled?: boolean
  onPageChange: (page: number) => void
}

export function AttendancePagination({
  page,
  size,
  totalElements,
  totalPages,
  label,
  disabled = false,
  onPageChange,
}: AttendancePaginationProps) {
  return (
    <div className="employee-pagination attendance-pagination">
      <span>{pageSummary(page, size, totalElements, label)}</span>
      <div>
        <button
          type="button"
          onClick={() => onPageChange(page - 1)}
          disabled={disabled || page <= 0}
        >
          Previous
        </button>
        <span>
          Page {page + 1} of {Math.max(totalPages, 1)}
        </span>
        <button
          type="button"
          onClick={() => onPageChange(page + 1)}
          disabled={disabled || (totalPages > 0 && page >= totalPages - 1)}
        >
          Next
        </button>
      </div>
    </div>
  )
}

interface AttendanceConfirmDialogProps {
  title: string
  message: string
  confirmLabel?: string
  busy?: boolean
  onConfirm: () => void
  onCancel: () => void
}

export function AttendanceConfirmDialog({
  title,
  message,
  confirmLabel = 'Confirm',
  busy = false,
  onConfirm,
  onCancel,
}: AttendanceConfirmDialogProps) {
  return (
    <div className="employee-dialog-backdrop">
      <div className="employee-dialog" role="dialog" aria-modal="true" aria-labelledby="attendance-confirm-title">
        <h2 id="attendance-confirm-title">{title}</h2>
        <p>{message}</p>
        <div className="employee-dialog-actions">
          <button
            type="button"
            className="employee-secondary-button"
            onClick={onCancel}
            disabled={busy}
          >
            Cancel
          </button>
          <button
            type="button"
            className="employee-danger-button"
            onClick={onConfirm}
            disabled={busy}
          >
            {busy ? 'Working...' : confirmLabel}
          </button>
        </div>
      </div>
    </div>
  )
}
