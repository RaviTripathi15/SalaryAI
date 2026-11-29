import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceConfirmDialog,
  AttendancePanel,
  AttendancePagination,
  AttendanceState,
} from '../components/AttendanceUi'
import { usePayrollLoader } from '../hooks/usePayrollLoader'
import * as payrollApi from '../api/payrollApi'
import type {
  PayrollPeriodResponse,
  PayrollRecordResponse,
} from '../api/payrollApi'
import { payrollMutationMessage } from '../utils/payrollSession'
import { formatDate, formatInstant, statusBadgeClass } from '../utils/attendanceUi'
import {
  formatMoney,
  formatMonth,
  formatUnits,
  labelStatus,
  labelWarning,
} from '../utils/payrollUi'

const MARK_PAID_FAILURE_MESSAGE =
  'Unable to update the payroll period. Please try again.'

export default function PayrollHistoryPage() {
  const navigate = useNavigate()
  const [page, setPage] = useState(0)
  const size = 20
  const [recordPage, setRecordPage] = useState(0)
  const [selectedPeriodId, setSelectedPeriodId] = useState<number | null>(null)
  const [selectedRecordId, setSelectedRecordId] = useState<number | null>(null)
  const [pendingMarkPaid, setPendingMarkPaid] =
    useState<PayrollPeriodResponse | null>(null)
  const [isMarkingPaid, setIsMarkingPaid] = useState(false)
  const [success, setSuccess] = useState('')
  const [pageError, setPageError] = useState('')
  const markPaidRef = useRef(false)

  const loadPeriods = useCallback(
    (signal: AbortSignal) => payrollApi.listPayrollPeriods({ page, size }, signal),
    [page, size],
  )
  const periods = usePayrollLoader(loadPeriods)

  const loadRecords = useCallback(
    (signal: AbortSignal) =>
      selectedPeriodId === null
        ? Promise.resolve(null)
        : payrollApi.listPayrollRecords(
            selectedPeriodId,
            { page: recordPage, size: 20 },
            signal,
          ),
    [recordPage, selectedPeriodId],
  )
  const records = usePayrollLoader(loadRecords)

  const loadPayslip = useCallback(
    (signal: AbortSignal) =>
      selectedRecordId === null
        ? Promise.resolve(null)
        : payrollApi.getPayrollRecord(selectedRecordId, signal),
    [selectedRecordId],
  )
  const payslip = usePayrollLoader(loadPayslip)

  const selectedPeriod = periods.data?.content.find(
    (period) => period.id === selectedPeriodId,
  )

  function selectPeriod(periodId: number) {
    setSelectedPeriodId(periodId)
    setSelectedRecordId(null)
    setRecordPage(0)
    setSuccess('')
    setPageError('')
  }

  async function confirmMarkPaid() {
    if (!pendingMarkPaid || markPaidRef.current) return

    markPaidRef.current = true
    setIsMarkingPaid(true)
    setPageError('')
    setSuccess('')

    try {
      await payrollApi.markPayrollPeriodPaid(
        pendingMarkPaid.id,
        pendingMarkPaid.version,
      )
      setSuccess(
        `${formatMonth(pendingMarkPaid.year, pendingMarkPaid.month)} marked as paid outside SalaryAI.`,
      )
      setPendingMarkPaid(null)
      await periods.reload()
      if (selectedPeriodId === pendingMarkPaid.id) await records.reload()
      if (selectedRecordId !== null) await payslip.reload()
    } catch (error) {
      const message = await payrollMutationMessage(
        error,
        MARK_PAID_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      markPaidRef.current = false
      setIsMarkingPaid(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Payroll history and payslips"
      subtitle="Review finalized payroll snapshots and record payments made outside SalaryAI."
      eyebrow="PAYROLL MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title="Finalized periods"
        description="Marking a period paid records an external payment only; SalaryAI does not send or verify bank transfers."
      >
        <AttendanceState
          isLoading={periods.isLoading}
          error={periods.error}
          empty={(periods.data?.content.length ?? 0) === 0}
          loadingLabel="Loading payroll periods..."
          emptyLabel="No payroll periods have been finalized yet."
        >
          {periods.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table payroll-table">
                  <thead>
                    <tr>
                      <th scope="col">Period</th>
                      <th scope="col">Status</th>
                      <th scope="col">Employees</th>
                      <th scope="col">Net total</th>
                      <th scope="col">Finalized</th>
                      <th scope="col">Paid</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {periods.data.content.map((period) => (
                      <tr key={period.id}>
                        <td data-label="Period">
                          <strong>
                            {formatMonth(period.year, period.month)}
                          </strong>
                        </td>
                        <td data-label="Status">
                          <span className={statusBadgeClass(period.status)}>
                            {labelStatus(period.status)}
                          </span>
                        </td>
                        <td data-label="Employees">{period.employeeCount}</td>
                        <td data-label="Net total">
                          {formatMoney(period.netTotal)}
                        </td>
                        <td data-label="Finalized">
                          {formatInstant(period.finalizedAt)}
                        </td>
                        <td data-label="Paid">
                          {formatInstant(period.markedPaidAt)}
                        </td>
                        <td data-label="Actions">
                          <div className="employee-row-actions">
                            <button
                              type="button"
                              className="employee-secondary-button"
                              onClick={() => selectPeriod(period.id)}
                            >
                              View records
                            </button>
                            <button
                              type="button"
                              className="employee-primary-button"
                              onClick={() => setPendingMarkPaid(period)}
                              disabled={
                                period.status !== 'FINALIZED' || isMarkingPaid
                              }
                            >
                              Mark paid
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <AttendancePagination
                page={periods.data.page}
                size={periods.data.size}
                totalElements={periods.data.totalElements}
                totalPages={periods.data.totalPages}
                label="payroll periods"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      <AttendancePanel
        title="Payroll records"
        description={
          selectedPeriod
            ? `Payslip snapshots for ${formatMonth(selectedPeriod.year, selectedPeriod.month)}.`
            : 'Select a period to view its employee records.'
        }
      >
        <AttendanceState
          isLoading={records.isLoading}
          error={records.error}
          empty={(records.data?.content.length ?? 0) === 0}
          loadingLabel="Loading payroll records..."
          emptyLabel={
            selectedPeriod
              ? 'No records found for this period.'
              : 'Select a period to view its records.'
          }
        >
          {records.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table payroll-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Status</th>
                      <th scope="col">Payable units</th>
                      <th scope="col">Gross</th>
                      <th scope="col">Net</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {records.data.content.map((record) => (
                      <tr key={record.id}>
                        <td data-label="Employee">
                          <strong>{record.employeeName}</strong>
                          <span className="attendance-cell-note">
                            {record.employeeCode}
                          </span>
                        </td>
                        <td data-label="Status">
                          <span className={statusBadgeClass(record.status)}>
                            {labelStatus(record.status)}
                          </span>
                        </td>
                        <td data-label="Payable units">
                          {formatUnits(record.payableUnits)}
                        </td>
                        <td data-label="Gross">
                          {formatMoney(record.grossAmount, record.currency)}
                        </td>
                        <td data-label="Net">
                          <strong>
                            {formatMoney(record.netAmount, record.currency)}
                          </strong>
                        </td>
                        <td data-label="Actions">
                          <button
                            type="button"
                            className="employee-secondary-button"
                            onClick={() => setSelectedRecordId(record.id)}
                          >
                            View payslip
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <AttendancePagination
                page={records.data.page}
                size={records.data.size}
                totalElements={records.data.totalElements}
                totalPages={records.data.totalPages}
                label="payroll records"
                onPageChange={setRecordPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      <AttendancePanel
        title="Payslip detail"
        description="Stored values are a snapshot of the calculation at finalization."
      >
        <AttendanceState
          isLoading={payslip.isLoading}
          error={payslip.error}
          empty={!payslip.data}
          loadingLabel="Loading payslip..."
          emptyLabel="Select a payslip to view its snapshot."
        >
          {payslip.data && <PayslipDetail record={payslip.data} />}
        </AttendanceState>
      </AttendancePanel>

      {pendingMarkPaid && (
        <AttendanceConfirmDialog
          title="Mark payroll as paid"
          message={`Mark ${formatMonth(pendingMarkPaid.year, pendingMarkPaid.month)} as paid? Use this only after your organization has paid these amounts outside SalaryAI.`}
          confirmLabel="Mark paid"
          busy={isMarkingPaid}
          onCancel={() => setPendingMarkPaid(null)}
          onConfirm={() => void confirmMarkPaid()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}

function PayslipDetail({ record }: { record: PayrollRecordResponse }) {
  return (
    <div className="attendance-page-grid">
      <div className="attendance-detail-grid">
        <div className="attendance-detail-row">
          <dt>Employee</dt>
          <dd>{record.employeeName}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Period</dt>
          <dd>{formatMonth(record.year, record.month)}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Status</dt>
          <dd>{labelStatus(record.status)}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Formula</dt>
          <dd>{record.formulaVersion}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Salary effective range</dt>
          <dd>
            {formatDate(record.salaryEffectiveFrom)} –{' '}
            {formatDate(record.salaryEffectiveTo)}
          </dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Attendance locked through</dt>
          <dd>{formatDate(record.attendancePayrollLockThrough)}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Payable units</dt>
          <dd>{formatUnits(record.payableUnits)}</dd>
        </div>
        <div className="attendance-detail-row">
          <dt>Net payable</dt>
          <dd>{formatMoney(record.netAmount, record.currency)}</dd>
        </div>
      </div>

      <p className="payroll-note">
        Gross {formatMoney(record.grossAmount, record.currency)} · Total
        deductions {formatMoney(record.totalDeductions, record.currency)}.
      </p>

      {record.warnings.length > 0 && (
        <ul className="payroll-message-list" aria-label="Payslip warnings">
          {record.warnings.map((warning) => (
            <li key={warning}>{labelWarning(warning)}</li>
          ))}
        </ul>
      )}

      <div className="employee-table-wrap">
        <table className="employee-table attendance-table payroll-table">
          <thead>
            <tr>
              <th scope="col">Line</th>
              <th scope="col">Type</th>
              <th scope="col">Amount</th>
            </tr>
          </thead>
          <tbody>
            {record.lines.length === 0 && (
              <tr>
                <td colSpan={3} data-label="Line">
                  No configured salary components.
                </td>
              </tr>
            )}
            {record.lines.map((line, index) => (
              <tr key={`${line.name}-${index}`}>
                <td data-label="Line">{line.name}</td>
                <td data-label="Type">{labelStatus(line.type)}</td>
                <td data-label="Amount">
                  {formatMoney(line.amount, record.currency)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}
