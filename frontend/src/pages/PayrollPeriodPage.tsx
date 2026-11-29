import { useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceConfirmDialog,
  AttendanceField,
  AttendancePanel,
  AttendanceState,
} from '../components/AttendanceUi'
import * as payrollApi from '../api/payrollApi'
import type { PayrollPreviewResponse } from '../api/payrollApi'
import { payrollMutationMessage } from '../utils/payrollSession'
import { formatDate, todayIsoDate } from '../utils/attendanceUi'
import {
  formatMoney,
  formatMonth,
  formatUnits,
  isValidYearMonth,
  labelStatus,
  labelWarning,
} from '../utils/payrollUi'

const PREVIEW_FAILURE_MESSAGE =
  'Unable to calculate the payroll preview. Please try again.'
const FINALIZE_FAILURE_MESSAGE =
  'Unable to finalize the payroll period. Please try again.'
const LOCK_WARNING = 'ATTENDANCE_NOT_LOCKED_THROUGH_PERIOD_END'

export default function PayrollPeriodPage() {
  const navigate = useNavigate()
  const today = todayIsoDate()
  const [year, setYear] = useState(today.slice(0, 4))
  const [month, setMonth] = useState(String(Number(today.slice(5, 7))))
  const [preview, setPreview] = useState<PayrollPreviewResponse | null>(null)
  const [isPreviewing, setIsPreviewing] = useState(false)
  const [isFinalizing, setIsFinalizing] = useState(false)
  const [previewError, setPreviewError] = useState('')
  const [pageError, setPageError] = useState('')
  const [success, setSuccess] = useState('')
  const [pendingFinalize, setPendingFinalize] = useState(false)
  const previewRef = useRef(false)
  const finalizeRef = useRef(false)

  const yearNumber = Number(year)
  const monthNumber = Number(month)
  const hasBlockingErrors = Boolean(
    preview?.employees.some((employee) => employee.errors.length > 0),
  )
  const isLockMissing = Boolean(
    preview && preview.periodWarnings.includes(LOCK_WARNING),
  )
  const canFinalize = Boolean(preview) && !hasBlockingErrors && !isLockMissing

  async function calculatePreview() {
    if (previewRef.current) return

    if (!isValidYearMonth(yearNumber, monthNumber)) {
      setPreviewError(
        'Enter a year between 2000 and 2100 and a month between 1 and 12.',
      )
      return
    }

    previewRef.current = true
    setIsPreviewing(true)
    setPreviewError('')
    setPageError('')
    setSuccess('')
    setPreview(null)

    try {
      const result = await payrollApi.previewPayrollPeriod({
        year: yearNumber,
        month: monthNumber,
      })
      setPreview(result)
    } catch (error) {
      const message = await payrollMutationMessage(
        error,
        PREVIEW_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPreviewError(message)
    } finally {
      previewRef.current = false
      setIsPreviewing(false)
    }
  }

  async function refreshPreview() {
    try {
      const refreshed = await payrollApi.previewPayrollPeriod({
        year: yearNumber,
        month: monthNumber,
      })
      setPreview(refreshed)
    } catch {
      // The success message remains; the displayed preview is stale but safe.
    }
  }

  async function confirmFinalize() {
    if (!preview || finalizeRef.current || !canFinalize) return

    finalizeRef.current = true
    setIsFinalizing(true)
    setPageError('')
    setSuccess('')

    try {
      await payrollApi.finalizePayrollPeriod({
        year: preview.year,
        month: preview.month,
      })
      setSuccess(
        `Payroll for ${formatMonth(preview.year, preview.month)} finalized successfully.`,
      )
      setPendingFinalize(false)
      await refreshPreview()
    } catch (error) {
      const message = await payrollMutationMessage(
        error,
        FINALIZE_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      finalizeRef.current = false
      setIsFinalizing(false)
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void calculatePreview()
  }

  return (
    <EmployeeWorkspaceLayout
      title="Payroll preview and finalization"
      subtitle="Calculate a monthly preview from locked attendance output before creating immutable payroll records."
      eyebrow="PAYROLL MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title="Select payroll period"
        description="Finalization fails if attendance is not locked through month end or salary configuration is missing or conflicting."
      >
        <form
          className="attendance-filter-grid"
          onSubmit={handleSubmit}
          noValidate
        >
          <AttendanceField id="payroll-year" label="Year">
            <input
              id="payroll-year"
              name="year"
              type="number"
              min={2000}
              max={2100}
              value={year}
              onChange={(event) => setYear(event.target.value)}
              required
            />
          </AttendanceField>

          <AttendanceField id="payroll-month" label="Month">
            <select
              id="payroll-month"
              name="month"
              value={month}
              onChange={(event) => setMonth(event.target.value)}
              required
            >
              {Array.from({ length: 12 }, (_, index) => index + 1).map(
                (value) => (
                  <option key={value} value={value}>
                    {formatMonth(2000, value)}
                  </option>
                ),
              )}
            </select>
          </AttendanceField>

          <button
            type="submit"
            className="employee-primary-button attendance-inline-action"
            disabled={isPreviewing}
          >
            {isPreviewing ? 'Calculating...' : 'Calculate preview'}
          </button>

          {previewError && (
            <p className="employee-error attendance-form-message" role="alert">
              {previewError}
            </p>
          )}
        </form>
      </AttendancePanel>

      <AttendancePanel
        title="Calculation result"
        description="Payroll records store a snapshot of these lines and warnings at finalization."
        actions={
          preview && (
            <button
              type="button"
              className="employee-primary-button"
              onClick={() => setPendingFinalize(true)}
              disabled={!canFinalize || isFinalizing}
            >
              Finalize period
            </button>
          )
        }
      >
        <AttendanceState
          isLoading={isPreviewing}
          error=""
          empty={!preview}
          loadingLabel="Calculating payroll preview..."
          emptyLabel="Calculate a preview to review employee results."
        >
          {preview && (
            <div className="attendance-page-grid">
              <div className="attendance-detail-grid">
                <div className="attendance-detail-row">
                  <dt>Period</dt>
                  <dd>{formatMonth(preview.year, preview.month)}</dd>
                </div>
                <div className="attendance-detail-row">
                  <dt>Formula</dt>
                  <dd>{preview.formulaVersion}</dd>
                </div>
                <div className="attendance-detail-row">
                  <dt>Attendance locked through</dt>
                  <dd>{formatDate(preview.attendancePayrollLockThrough)}</dd>
                </div>
                <div className="attendance-detail-row">
                  <dt>Employees</dt>
                  <dd>{preview.employeeCount}</dd>
                </div>
              </div>

              <p className="payroll-note">{preview.formulaDescription}</p>

              {preview.periodWarnings.length > 0 && (
                <ul className="payroll-message-list" aria-label="Period warnings">
                  {preview.periodWarnings.map((warning) => (
                    <li key={warning}>{labelWarning(warning)}</li>
                  ))}
                </ul>
              )}

              {hasBlockingErrors && (
                <p className="employee-error" role="alert">
                  Resolve employee errors before finalizing this period.
                </p>
              )}
              {isLockMissing && (
                <p className="employee-error" role="alert">
                  Attendance must be payroll locked through the end of the
                  period before finalization.
                </p>
              )}

              <div className="employee-table-wrap">
                <table className="employee-table attendance-table payroll-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Status</th>
                      <th scope="col">Payable units</th>
                      <th scope="col">Gross</th>
                      <th scope="col">Deductions</th>
                      <th scope="col">Net</th>
                      <th scope="col">Notes</th>
                    </tr>
                  </thead>
                  <tbody>
                    {preview.employees.map((employee) => (
                      <tr key={employee.employeeId}>
                        <td data-label="Employee">
                          <strong>{employee.employeeName}</strong>
                          <span className="attendance-cell-note">
                            {employee.employeeCode}
                          </span>
                        </td>
                        <td data-label="Status">
                          <span className="employee-badge">
                            {labelStatus(employee.status)}
                          </span>
                        </td>
                        <td data-label="Payable units">
                          {formatUnits(employee.payableUnits)}
                        </td>
                        <td data-label="Gross">
                          {formatMoney(employee.grossAmount, employee.currency)}
                        </td>
                        <td data-label="Deductions">
                          {formatMoney(
                            employee.totalDeductions,
                            employee.currency,
                          )}
                        </td>
                        <td data-label="Net">
                          <strong>
                            {formatMoney(employee.netAmount, employee.currency)}
                          </strong>
                        </td>
                        <td data-label="Notes">
                          {employee.errors.map((error) => (
                            <span
                              className="payroll-note-error"
                              key={`error-${error}`}
                            >
                              {labelWarning(error)}
                            </span>
                          ))}
                          {employee.warnings.map((warning) => (
                            <span
                              className="attendance-cell-note"
                              key={`warning-${warning}`}
                            >
                              {labelWarning(warning)}
                            </span>
                          ))}
                          {employee.errors.length === 0 &&
                            employee.warnings.length === 0 &&
                            '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {preview.employees.length > 0 && (
                <div className="attendance-detail-grid">
                  {preview.employees.map((employee) => (
                    <div className="attendance-detail-row" key={`lines-${employee.employeeId}`}>
                      <dt>{employee.employeeCode} lines</dt>
                      <dd>
                        {employee.lines.length === 0
                          ? 'No configured components'
                          : employee.lines
                              .map(
                                (line) =>
                                  `${line.name}: ${formatMoney(
                                    line.amount,
                                    employee.currency,
                                  )}`,
                              )
                              .join(' · ')}
                      </dd>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}
        </AttendanceState>
      </AttendancePanel>

      {pendingFinalize && preview && (
        <AttendanceConfirmDialog
          title="Finalize payroll period"
          message={`Finalize ${formatMonth(preview.year, preview.month)} for ${preview.employeeCount} employee(s)? This stores immutable payroll records. Marking paid later only records an external payment.`}
          confirmLabel="Finalize payroll"
          busy={isFinalizing}
          onCancel={() => setPendingFinalize(false)}
          onConfirm={() => void confirmFinalize()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}
