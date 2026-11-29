import { useCallback, useRef, useState } from 'react'
import type { FormEvent } from 'react'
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
import { usePayrollLoader } from '../hooks/usePayrollLoader'
import { listEmployees } from '../api/employeeApi'
import type { Employee } from '../api/employeeApi'
import * as payrollApi from '../api/payrollApi'
import type {
  SalaryComponentRequest,
  SalaryComponentType,
  SalaryConfigurationResponse,
} from '../api/payrollApi'
import { payrollMutationMessage } from '../utils/payrollSession'
import { formatDate } from '../utils/attendanceUi'
import {
  formatMoney,
  isValidIsoDate,
  isValidMoneyInput,
  labelStatus,
} from '../utils/payrollUi'

const SAVE_FAILURE_MESSAGE =
  'Unable to save the salary configuration. Please try again.'
const DEACTIVATE_FAILURE_MESSAGE =
  'Unable to deactivate the salary configuration. Please try again.'

interface ConfigurationFormProps {
  item: SalaryConfigurationResponse | null
  employees: Employee[]
  employeesLoading: boolean
  onSaved: (message: string) => void
  onInvalid: () => void
  onCancel: () => void
}

function isComponentType(value: string): value is SalaryComponentType {
  return value === 'EARNING' || value === 'DEDUCTION'
}

function ConfigurationForm({
  item,
  employees,
  employeesLoading,
  onSaved,
  onInvalid,
  onCancel,
}: ConfigurationFormProps) {
  const [employeeId, setEmployeeId] = useState<number | ''>(
    item?.employeeId ?? '',
  )
  const [currency, setCurrency] = useState(item?.currency ?? '')
  const [basicSalary, setBasicSalary] = useState(
    item ? String(item.basicSalary) : '',
  )
  const [attendanceUnits, setAttendanceUnits] = useState(
    item ? String(item.attendanceUnitsPerMonth) : '',
  )
  const [effectiveFrom, setEffectiveFrom] = useState(item?.effectiveFrom ?? '')
  const [effectiveTo, setEffectiveTo] = useState(item?.effectiveTo ?? '')
  const [components, setComponents] = useState<SalaryComponentRequest[]>(
    item?.components.map((component) => ({
      type: component.type,
      name: component.name,
      amount: String(component.amount),
    })) ?? [],
  )
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  function updateComponent(
    index: number,
    patch: Partial<SalaryComponentRequest>,
  ) {
    setComponents((current) =>
      current.map((component, position) =>
        position === index ? { ...component, ...patch } : component,
      ),
    )
  }

  function validate(): string {
    if (!item && employeeId === '') return 'Employee is required.'
    if (!/^[A-Za-z]{3}$/.test(currency.trim())) {
      return 'Currency must be a three-letter code.'
    }
    if (!isValidMoneyInput(basicSalary)) {
      return 'Basic salary must not be negative and have at most two decimal places.'
    }
    const units = Number(attendanceUnits)
    if (!Number.isInteger(units) || units < 1 || units > 31) {
      return 'Attendance units per month must be between 1 and 31.'
    }
    if (!isValidIsoDate(effectiveFrom)) {
      return 'Effective from must be a date between 2000-01-01 and 2100-12-31.'
    }
    if (effectiveTo && !isValidIsoDate(effectiveTo)) {
      return 'Effective to must be a date between 2000-01-01 and 2100-12-31.'
    }
    if (effectiveTo && effectiveTo < effectiveFrom) {
      return 'Effective to must not be before effective from.'
    }
    if (components.length > 50) {
      return 'A salary configuration can have at most 50 components.'
    }

    const normalized: SalaryComponentRequest[] = []
    const seen = new Set<string>()
    for (const component of components) {
      if (!isComponentType(component.type)) {
        return 'Component type is required.'
      }
      const name = component.name.trim()
      if (name.length === 0 || name.length > 100) {
        return 'Component name must be between 1 and 100 characters.'
      }
      if (!isValidMoneyInput(component.amount)) {
        return 'Component amount must not be negative and have at most two decimal places.'
      }
      const key = `${component.type}:${name.toUpperCase()}`
      if (seen.has(key)) {
        return 'Duplicate component names are not allowed for the same type.'
      }
      seen.add(key)
      normalized.push({ type: component.type, name, amount: component.amount.trim() })
    }

    return ''
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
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

    const payload = {
      currency: currency.trim().toUpperCase(),
      paymentFrequency: 'MONTHLY' as const,
      basicSalary: basicSalary.trim(),
      attendanceUnitsPerMonth: Number(attendanceUnits),
      effectiveFrom,
      effectiveTo: effectiveTo || null,
      components: components.map((component) => ({
        type: component.type,
        name: component.name.trim(),
        amount: component.amount.trim(),
      })),
    }

    try {
      if (item) {
        await payrollApi.updateSalaryConfiguration(item.id, {
          version: item.version,
          ...payload,
        })
        onSaved('Salary configuration updated successfully.')
      } else {
        await payrollApi.createSalaryConfiguration({
          employeeId: Number(employeeId),
          ...payload,
        })
        onSaved('Salary configuration created successfully.')
        setEmployeeId('')
        setCurrency('')
        setBasicSalary('')
        setAttendanceUnits('')
        setEffectiveFrom('')
        setEffectiveTo('')
        setComponents([])
      }
    } catch (saveError) {
      const message = await payrollMutationMessage(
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
    <form
      className="attendance-form-grid"
      onSubmit={(event) => void handleSubmit(event)}
      noValidate
    >
      <AttendanceEmployeeSelect
        id="config-employee"
        label="Employee"
        employees={employees}
        value={employeeId}
        onChange={setEmployeeId}
        required={!item}
        disabled={Boolean(item) || employeesLoading}
        placeholder="Select an employee"
        truncated
      />

      <AttendanceField id="config-currency" label="Currency">
        <input
          id="config-currency"
          name="currency"
          value={currency}
          maxLength={3}
          onChange={(event) => setCurrency(event.target.value.toUpperCase())}
          required
        />
      </AttendanceField>

      <AttendanceField id="config-basic" label="Basic salary">
        <input
          id="config-basic"
          name="basicSalary"
          value={basicSalary}
          inputMode="decimal"
          onChange={(event) => setBasicSalary(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField
        id="config-units"
        label="Attendance units per month"
        hint="The divisor used to price unpaid absence units."
      >
        <input
          id="config-units"
          name="attendanceUnitsPerMonth"
          type="number"
          min={1}
          max={31}
          value={attendanceUnits}
          onChange={(event) => setAttendanceUnits(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="config-effective-from" label="Effective from">
        <input
          id="config-effective-from"
          name="effectiveFrom"
          type="date"
          value={effectiveFrom}
          onChange={(event) => setEffectiveFrom(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField
        id="config-effective-to"
        label="Effective to"
        hint="Leave empty for an open-ended configuration."
      >
        <input
          id="config-effective-to"
          name="effectiveTo"
          type="date"
          value={effectiveTo}
          onChange={(event) => setEffectiveTo(event.target.value)}
        />
      </AttendanceField>

      <div className="payroll-component-editor">
        <div className="payroll-component-header">
          <strong>Salary components</strong>
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() =>
              setComponents((current) => [
                ...current,
                { type: 'EARNING', name: '', amount: '' },
              ])
            }
            disabled={isSaving || components.length >= 50}
          >
            Add component
          </button>
        </div>

        <p className="attendance-field-hint">
          Earnings and deductions are configuration only. No statutory rules
          are inferred.
        </p>

        {components.length === 0 && (
          <p className="employee-empty-state">
            No additional components configured.
          </p>
        )}

        {components.map((component, index) => (
          <div className="payroll-component-row" key={index}>
            <AttendanceField
              id={`config-component-type-${index}`}
              label="Type"
            >
              <select
                id={`config-component-type-${index}`}
                value={component.type}
                onChange={(event) =>
                  updateComponent(index, {
                    type: event.target.value as SalaryComponentType,
                  })
                }
                disabled={isSaving}
              >
                <option value="EARNING">Earning</option>
                <option value="DEDUCTION">Deduction</option>
              </select>
            </AttendanceField>

            <AttendanceField
              id={`config-component-name-${index}`}
              label="Name"
            >
              <input
                id={`config-component-name-${index}`}
                value={component.name}
                maxLength={100}
                onChange={(event) =>
                  updateComponent(index, { name: event.target.value })
                }
                disabled={isSaving}
              />
            </AttendanceField>

            <AttendanceField
              id={`config-component-amount-${index}`}
              label="Amount"
            >
              <input
                id={`config-component-amount-${index}`}
                value={component.amount}
                inputMode="decimal"
                onChange={(event) =>
                  updateComponent(index, { amount: event.target.value })
                }
                disabled={isSaving}
              />
            </AttendanceField>

            <button
              type="button"
              className="employee-danger-button"
              onClick={() =>
                setComponents((current) =>
                  current.filter((_, position) => position !== index),
                )
              }
              disabled={isSaving}
            >
              Remove
            </button>
          </div>
        ))}
      </div>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button
          type="submit"
          className="employee-primary-button"
          disabled={isSaving || employeesLoading}
        >
          {isSaving
            ? 'Saving...'
            : item
              ? 'Update configuration'
              : 'Create configuration'}
        </button>
        {item && (
          <button
            type="button"
            className="employee-secondary-button"
            onClick={onCancel}
            disabled={isSaving}
          >
            Cancel edit
          </button>
        )}
      </div>
    </form>
  )
}

export default function PayrollConfigurationPage() {
  const navigate = useNavigate()
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [employeeFilter, setEmployeeFilter] = useState<number | ''>('')
  const [editing, setEditing] = useState<SalaryConfigurationResponse | null>(
    null,
  )
  const [pendingDeactivate, setPendingDeactivate] =
    useState<SalaryConfigurationResponse | null>(null)
  const [success, setSuccess] = useState('')
  const [pageError, setPageError] = useState('')
  const [isDeactivating, setIsDeactivating] = useState(false)
  const deactivateRef = useRef(false)

  const loadConfigurations = useCallback(
    (signal: AbortSignal) =>
      payrollApi.listSalaryConfigurations(
        { employeeId: employeeFilter === '' ? null : employeeFilter, page, size },
        signal,
      ),
    [employeeFilter, page, size],
  )
  const configurations = usePayrollLoader(loadConfigurations)

  const loadEmployees = useCallback(
    (signal: AbortSignal) =>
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
  const employees = usePayrollLoader(loadEmployees)

  function handleSaved(message: string) {
    setSuccess(message)
    setPageError('')
    setEditing(null)
    void configurations.reload()
  }

  async function confirmDeactivate() {
    if (!pendingDeactivate || deactivateRef.current) return

    deactivateRef.current = true
    setIsDeactivating(true)
    setPageError('')

    try {
      await payrollApi.deactivateSalaryConfiguration(
        pendingDeactivate.id,
        pendingDeactivate.version,
      )
      setSuccess('Salary configuration deactivated successfully.')
      setPendingDeactivate(null)
      setEditing(null)
      await configurations.reload()
    } catch (deactivateError) {
      const message = await payrollMutationMessage(
        deactivateError,
        DEACTIVATE_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      deactivateRef.current = false
      setIsDeactivating(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Salary configurations"
      subtitle="Maintain effective-dated basic salary and organization-defined components."
      eyebrow="PAYROLL MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title={editing ? 'Edit salary configuration' : 'Add salary configuration'}
        description="A payroll month requires a configuration that covers the whole month."
      >
        <ConfigurationForm
          key={
            editing
              ? `configuration-${editing.id}-${editing.version}`
              : 'configuration-new'
          }
          item={editing}
          employees={employees.data?.content ?? []}
          employeesLoading={employees.isLoading}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
          onCancel={() => setEditing(null)}
        />
        {employees.error && (
          <p className="employee-error" role="alert">
            {employees.error}
          </p>
        )}
      </AttendancePanel>

      <AttendancePanel title="Configured salaries">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceEmployeeSelect
            id="config-filter-employee"
            label="Filter by employee"
            employees={employees.data?.content ?? []}
            value={employeeFilter}
            onChange={(value) => {
              setEmployeeFilter(value)
              setPage(0)
            }}
            disabled={employees.isLoading}
            placeholder="All employees"
            truncated
          />

          <AttendanceField id="config-page-size" label="Rows per page">
            <select
              id="config-page-size"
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

        <AttendanceState
          isLoading={configurations.isLoading}
          error={configurations.error}
          empty={(configurations.data?.content.length ?? 0) === 0}
          loadingLabel="Loading salary configurations..."
          emptyLabel="No salary configurations match these filters."
        >
          {configurations.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table payroll-table">
                  <thead>
                    <tr>
                      <th scope="col">Employee</th>
                      <th scope="col">Currency</th>
                      <th scope="col">Basic</th>
                      <th scope="col">Divisor</th>
                      <th scope="col">Effective range</th>
                      <th scope="col">Components</th>
                      <th scope="col">Status</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {configurations.data.content.map((configuration) => (
                      <tr key={configuration.id}>
                        <td data-label="Employee">
                          <strong>{configuration.employeeName}</strong>
                          <span className="attendance-cell-note">
                            {configuration.employeeCode}
                          </span>
                        </td>
                        <td data-label="Currency">{configuration.currency}</td>
                        <td data-label="Basic">
                          {formatMoney(
                            configuration.basicSalary,
                            configuration.currency,
                          )}
                        </td>
                        <td data-label="Divisor">
                          {configuration.attendanceUnitsPerMonth}
                        </td>
                        <td data-label="Effective range">
                          {formatDate(configuration.effectiveFrom)} –{' '}
                          {formatDate(configuration.effectiveTo)}
                        </td>
                        <td data-label="Components">
                          {configuration.components.length}
                        </td>
                        <td data-label="Status">
                          <span
                            className={
                              configuration.active
                                ? 'employee-badge employee-badge-active'
                                : 'employee-badge employee-badge-inactive'
                            }
                          >
                            {labelStatus(
                              configuration.active ? 'ACTIVE' : 'INACTIVE',
                            )}
                          </span>
                        </td>
                        <td data-label="Actions">
                          <div className="employee-row-actions">
                            <button
                              type="button"
                              className="employee-secondary-button"
                              onClick={() => setEditing(configuration)}
                            >
                              Edit
                            </button>
                            <button
                              type="button"
                              className="employee-danger-button"
                              onClick={() => setPendingDeactivate(configuration)}
                              disabled={!configuration.active || isDeactivating}
                            >
                              Deactivate
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <AttendancePagination
                page={configurations.data.page}
                size={configurations.data.size}
                totalElements={configurations.data.totalElements}
                totalPages={configurations.data.totalPages}
                label="salary configurations"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      {pendingDeactivate && (
        <AttendanceConfirmDialog
          title="Deactivate salary configuration"
          message={`Deactivate the configuration effective ${pendingDeactivate.effectiveFrom} for ${pendingDeactivate.employeeName}?`}
          confirmLabel="Deactivate"
          busy={isDeactivating}
          onCancel={() => setPendingDeactivate(null)}
          onConfirm={() => void confirmDeactivate()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}
