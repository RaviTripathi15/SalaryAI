import { act } from 'react'
import type { ReactElement } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { PayrollApiError } from '../api/payrollApi'
import PayrollDashboardPage from './PayrollDashboardPage'
import PayrollConfigurationPage from './PayrollConfigurationPage'
import PayrollPeriodPage from './PayrollPeriodPage'
import PayrollHistoryPage from './PayrollHistoryPage'
import {
  sampleConfiguration,
  samplePeriod,
  samplePreview,
  sampleRecord,
  payrollPage,
} from '../test/payrollTestUtils'
import { employeePage } from '../test/employeeTestUtils'
import {
  click,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
  submitForm,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  listSalaryConfigurations: vi.fn(),
  getSalaryConfiguration: vi.fn(),
  createSalaryConfiguration: vi.fn(),
  updateSalaryConfiguration: vi.fn(),
  deactivateSalaryConfiguration: vi.fn(),
  previewPayrollPeriod: vi.fn(),
  finalizePayrollPeriod: vi.fn(),
  listPayrollPeriods: vi.fn(),
  listPayrollRecords: vi.fn(),
  markPayrollPeriodPaid: vi.fn(),
  getPayrollRecord: vi.fn(),
  listEmployees: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/payrollApi', async () => {
  const actual = await vi.importActual<typeof import('../api/payrollApi')>(
    '../api/payrollApi',
  )
  return {
    ...actual,
    listSalaryConfigurations: apiMocks.listSalaryConfigurations,
    getSalaryConfiguration: apiMocks.getSalaryConfiguration,
    createSalaryConfiguration: apiMocks.createSalaryConfiguration,
    updateSalaryConfiguration: apiMocks.updateSalaryConfiguration,
    deactivateSalaryConfiguration: apiMocks.deactivateSalaryConfiguration,
    previewPayrollPeriod: apiMocks.previewPayrollPeriod,
    finalizePayrollPeriod: apiMocks.finalizePayrollPeriod,
    listPayrollPeriods: apiMocks.listPayrollPeriods,
    listPayrollRecords: apiMocks.listPayrollRecords,
    markPayrollPeriodPaid: apiMocks.markPayrollPeriodPaid,
    getPayrollRecord: apiMocks.getPayrollRecord,
  }
})

vi.mock('../api/employeeApi', async () => {
  const actual = await vi.importActual<typeof import('../api/employeeApi')>(
    '../api/employeeApi',
  )
  return { ...actual, listEmployees: apiMocks.listEmployees }
})

vi.mock('../api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationApi')>(
    '../api/organizationApi',
  )
  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
    logoutOrganization: apiMocks.logoutOrganization,
  }
})

function renderPage(element: ReactElement, path: string) {
  return renderEmployeeRoute(element, path, path)
}

function clickButton(container: HTMLElement, label: string) {
  const button = Array.from(container.querySelectorAll('button')).find(
    (candidate) => candidate.textContent?.trim() === label,
  )
  if (!button) throw new Error(`Button "${label}" was not rendered`)

  act(() => {
    button.click()
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  apiMocks.getCurrentOrganization.mockResolvedValue({
    id: 7,
    name: 'Acme',
    email: 'admin@example.com',
    role: 'ORGANIZATION_ADMIN',
  })
  apiMocks.logoutOrganization.mockResolvedValue({ message: 'Signed out' })
  apiMocks.listEmployees.mockResolvedValue(employeePage())
  apiMocks.listSalaryConfigurations.mockResolvedValue(
    payrollPage([sampleConfiguration]),
  )
  apiMocks.getSalaryConfiguration.mockResolvedValue(sampleConfiguration)
  apiMocks.createSalaryConfiguration.mockResolvedValue(sampleConfiguration)
  apiMocks.updateSalaryConfiguration.mockResolvedValue(sampleConfiguration)
  apiMocks.deactivateSalaryConfiguration.mockResolvedValue(sampleConfiguration)
  apiMocks.previewPayrollPeriod.mockResolvedValue(samplePreview)
  apiMocks.finalizePayrollPeriod.mockResolvedValue(samplePeriod)
  apiMocks.listPayrollPeriods.mockResolvedValue(payrollPage([samplePeriod]))
  apiMocks.listPayrollRecords.mockResolvedValue(payrollPage([sampleRecord]))
  apiMocks.markPayrollPeriodPaid.mockResolvedValue({
    ...samplePeriod,
    status: 'PAID',
    markedPaidAt: '2026-06-30T19:00:00Z',
    markedPaidBy: 'admin@example.com',
    version: 2,
  })
  apiMocks.getPayrollRecord.mockResolvedValue(sampleRecord)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('PayrollDashboardPage', () => {
  it('links the payroll workflow and explains the paid marker', async () => {
    const view = renderPage(
      <PayrollDashboardPage />,
      '/organization/payroll',
    )
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Manage salary configurations')
    expect(text).toContain('Preview and finalize a period')
    expect(text).toContain('does not send bank transfers')
    view.unmount()
  })
})

describe('PayrollConfigurationPage', () => {
  it('validates before saving and creates a configuration', async () => {
    const view = renderPage(
      <PayrollConfigurationPage />,
      '/organization/payroll/configurations',
    )
    await settle()

    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain('Employee is required.')
    expect(apiMocks.createSalaryConfiguration).not.toHaveBeenCalled()

    setSelect(view.container, 'config-employee', '11')
    setInput(view.container, 'config-currency', 'usd')
    setInput(view.container, 'config-basic', '22000.00')
    setInput(view.container, 'config-units', '22')
    setInput(view.container, 'config-effective-from', '2026-01-01')
    submitForm(view.container)
    await settle()

    expect(apiMocks.createSalaryConfiguration).toHaveBeenCalledWith({
      employeeId: 11,
      currency: 'USD',
      paymentFrequency: 'MONTHLY',
      basicSalary: '22000.00',
      attendanceUnitsPerMonth: 22,
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      components: [],
    })
    expect(pageText(view.container)).toContain(
      'Salary configuration created successfully.',
    )
    view.unmount()
  })

  it('validates the effective range and attendance units before calling the API', async () => {
    const view = renderPage(
      <PayrollConfigurationPage />,
      '/organization/payroll/configurations',
    )
    await settle()

    setSelect(view.container, 'config-employee', '11')
    setInput(view.container, 'config-currency', 'USD')
    setInput(view.container, 'config-basic', '22000.00')
    setInput(view.container, 'config-units', '22')
    setInput(view.container, 'config-effective-from', '2026-06-01')
    setInput(view.container, 'config-effective-to', '2026-05-31')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain(
      'Effective to must not be before effective from.',
    )
    expect(apiMocks.createSalaryConfiguration).not.toHaveBeenCalled()

    setInput(view.container, 'config-units', '0')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain(
      'Attendance units per month must be between 1 and 31.',
    )
    expect(apiMocks.createSalaryConfiguration).not.toHaveBeenCalled()

    setInput(view.container, 'config-units', '32')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain(
      'Attendance units per month must be between 1 and 31.',
    )
    expect(apiMocks.createSalaryConfiguration).not.toHaveBeenCalled()

    setInput(view.container, 'config-units', '31')
    setInput(view.container, 'config-effective-to', '2026-12-31')
    submitForm(view.container)
    await settle()
    expect(apiMocks.createSalaryConfiguration).toHaveBeenCalledWith(
      expect.objectContaining({
        attendanceUnitsPerMonth: 31,
        effectiveTo: '2026-12-31',
      }),
    )
    view.unmount()
  })

  it.each([
    'Salary configuration changed. Please reload and retry.',
    'Finalized payroll periods cannot be changed.',
  ])('surfaces safe update conflict "%s"', async (message) => {
    apiMocks.updateSalaryConfiguration.mockRejectedValueOnce(
      new PayrollApiError(409, message),
    )

    const view = renderPage(
      <PayrollConfigurationPage />,
      '/organization/payroll/configurations',
    )
    await settle()
    clickButton(view.container, 'Edit')
    submitForm(view.container)
    await settle()

    expect(apiMocks.updateSalaryConfiguration).toHaveBeenCalledWith(
      30,
      expect.objectContaining({ version: 3 }),
    )
    expect(pageText(view.container)).toContain(message)
    expect(pageText(view.container)).not.toContain('db host=')
    view.unmount()
  })

  it('surfaces safe server conflicts and confirms deactivation', async () => {
    apiMocks.createSalaryConfiguration.mockRejectedValueOnce(
      new PayrollApiError(
        409,
        'Salary configuration overlaps an existing effective range.',
      ),
    )

    const view = renderPage(
      <PayrollConfigurationPage />,
      '/organization/payroll/configurations',
    )
    await settle()

    setSelect(view.container, 'config-employee', '11')
    setInput(view.container, 'config-currency', 'USD')
    setInput(view.container, 'config-basic', '10000.00')
    setInput(view.container, 'config-units', '22')
    setInput(view.container, 'config-effective-from', '2026-02-01')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain(
      'Salary configuration overlaps an existing effective range.',
    )
    expect(pageText(view.container)).not.toContain('host=')

    click(view.container, 'tbody .employee-danger-button')
    await settle()
    expect(view.container.querySelector('[role="dialog"]')).not.toBeNull()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.deactivateSalaryConfiguration).toHaveBeenCalledWith(30, 3)
    expect(pageText(view.container)).toContain(
      'Salary configuration deactivated successfully.',
    )
    view.unmount()
  })
})

describe('PayrollPeriodPage', () => {
  it('calculates a preview and finalizes after confirmation', async () => {
    const view = renderPage(
      <PayrollPeriodPage />,
      '/organization/payroll/periods',
    )
    await settle()

    setInput(view.container, 'payroll-year', '2026')
    setSelect(view.container, 'payroll-month', '6')
    submitForm(view.container)
    await settle()

    expect(apiMocks.previewPayrollPeriod).toHaveBeenCalledWith({
      year: 2026,
      month: 6,
    })
    expect(pageText(view.container)).toContain('21,000.00')
    expect(pageText(view.container)).toContain('Formula')

    clickButton(view.container, 'Finalize period')
    await settle()
    expect(view.container.querySelector('[role="dialog"]')).not.toBeNull()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.finalizePayrollPeriod).toHaveBeenCalledWith({
      year: 2026,
      month: 6,
    })
    expect(pageText(view.container)).toContain('finalized successfully')
    view.unmount()
  })

  it('blocks finalization when the preview contains errors or an unlocked period', async () => {
    apiMocks.previewPayrollPeriod.mockResolvedValueOnce({
      ...samplePreview,
      periodWarnings: ['ATTENDANCE_NOT_LOCKED_THROUGH_PERIOD_END'],
      employees: [
        {
          ...samplePreview.employees[0],
          errors: ['MISSING_SALARY_CONFIGURATION'],
        },
      ],
    })

    const view = renderPage(
      <PayrollPeriodPage />,
      '/organization/payroll/periods',
    )
    await settle()
    submitForm(view.container)
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Resolve employee errors before finalizing')
    expect(text).toContain('Attendance must be payroll locked')
    const finalizeButton = Array.from(view.container.querySelectorAll('button')).find(
      (button) => button.textContent?.trim() === 'Finalize period',
    )
    expect(finalizeButton?.disabled).toBe(true)
    view.unmount()
  })

  it('disables finalization for blocking attendance errors and shows safe labels', async () => {
    apiMocks.previewPayrollPeriod.mockResolvedValueOnce({
      ...samplePreview,
      periodWarnings: [],
      employees: [
        {
          ...samplePreview.employees[0],
          errors: [
            'MISSING_DAILY_ATTENDANCE_RECORDS',
            'INCOMPLETE_ATTENDANCE_RECORDS',
          ],
          warnings: [],
        },
      ],
    })

    const view = renderPage(
      <PayrollPeriodPage />,
      '/organization/payroll/periods',
    )
    await settle()
    submitForm(view.container)
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Some working days have no daily attendance record.')
    expect(text).toContain(
      'Some attendance records are incomplete. Correct them before finalizing.',
    )
    expect(text).toContain('Resolve employee errors before finalizing')
    expect(text).not.toContain('MISSING_DAILY_ATTENDANCE_RECORDS')
    expect(text).not.toContain('INCOMPLETE_ATTENDANCE_RECORDS')

    const finalizeButton = Array.from(
      view.container.querySelectorAll('button'),
    ).find((button) => button.textContent?.trim() === 'Finalize period')
    expect(finalizeButton?.disabled).toBe(true)
    expect(apiMocks.finalizePayrollPeriod).not.toHaveBeenCalled()
    view.unmount()
  })

  it('allows finalization when unpaid leave is only a warning', async () => {
    apiMocks.previewPayrollPeriod.mockResolvedValueOnce({
      ...samplePreview,
      employees: [
        {
          ...samplePreview.employees[0],
          errors: [],
          warnings: ['UNPAID_LEAVE_DEDUCTED'],
        },
      ],
    })

    const view = renderPage(
      <PayrollPeriodPage />,
      '/organization/payroll/periods',
    )
    await settle()
    submitForm(view.container)
    await settle()

    expect(pageText(view.container)).toContain('2.0')
    expect(pageText(view.container)).toContain(
      'Approved unpaid leave was deducted.',
    )
    expect(pageText(view.container)).not.toContain(
      'Resolve employee errors before finalizing',
    )

    clickButton(view.container, 'Finalize period')
    await settle()
    expect(view.container.querySelector('[role="dialog"]')).not.toBeNull()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()
    expect(apiMocks.finalizePayrollPeriod).toHaveBeenCalledWith({
      year: 2026,
      month: 6,
    })
    expect(pageText(view.container)).toContain('finalized successfully')
    view.unmount()
  })

  it('shows safe preview validation errors', async () => {
    apiMocks.previewPayrollPeriod.mockRejectedValueOnce(
      new PayrollApiError(400, 'Attendance settings are required before payroll can be calculated.'),
    )

    const view = renderPage(
      <PayrollPeriodPage />,
      '/organization/payroll/periods',
    )
    await settle()
    submitForm(view.container)
    await settle()

    expect(pageText(view.container)).toContain(
      'Attendance settings are required before payroll can be calculated.',
    )
    view.unmount()
  })
})

describe('PayrollHistoryPage', () => {
  it('loads records, opens a payslip and records an external payment', async () => {
    const view = renderPage(
      <PayrollHistoryPage />,
      '/organization/payroll/history',
    )
    await settle()

    expect(pageText(view.container)).toContain('June 2026')
    expect(pageText(view.container)).toContain('Marking a period paid records an external payment only')

    clickButton(view.container, 'View records')
    await settle()
    expect(apiMocks.listPayrollRecords).toHaveBeenCalledWith(
      50,
      { page: 0, size: 20 },
      expect.any(AbortSignal),
    )

    clickButton(view.container, 'View payslip')
    await settle()
    expect(apiMocks.getPayrollRecord).toHaveBeenCalledWith(
      60,
      expect.any(AbortSignal),
    )
    expect(pageText(view.container)).toContain('Allowance')
    expect(pageText(view.container)).toContain('21,000.00')

    clickButton(view.container, 'Mark paid')
    await settle()
    expect(view.container.querySelector('[role="dialog"]')).not.toBeNull()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.markPayrollPeriodPaid).toHaveBeenCalledWith(50, 1)
    expect(pageText(view.container)).toContain('marked as paid outside SalaryAI')
    view.unmount()
  })

  it('surfaces safe mark-paid conflicts without raw details', async () => {
    apiMocks.markPayrollPeriodPaid.mockRejectedValueOnce(
      new PayrollApiError(409, 'Payroll period conflicts with an existing record.'),
    )

    const view = renderPage(
      <PayrollHistoryPage />,
      '/organization/payroll/history',
    )
    await settle()
    clickButton(view.container, 'Mark paid')
    await settle()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(pageText(view.container)).toContain(
      'Payroll period conflicts with an existing record.',
    )
    expect(pageText(view.container)).not.toContain('db host=')
    view.unmount()
  })

  it('redirects on a 401 session failure while marking paid', async () => {
    apiMocks.markPayrollPeriodPaid.mockRejectedValueOnce(
      new PayrollApiError(401, 'raw session details'),
    )

    const view = renderPage(
      <PayrollHistoryPage />,
      '/organization/payroll/history',
    )
    await settle()
    clickButton(view.container, 'Mark paid')
    await settle()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(pageText(view.container)).toContain('Sign in page')
    expect(pageText(view.container)).not.toContain('raw session details')
    view.unmount()
  })

  it('disables mark paid for an already paid period', async () => {
    apiMocks.listPayrollPeriods.mockResolvedValue(
      payrollPage([
        {
          ...samplePeriod,
          status: 'PAID',
          markedPaidAt: '2026-06-30T19:00:00Z',
          markedPaidBy: 'admin@example.com',
        },
      ]),
    )

    const view = renderPage(
      <PayrollHistoryPage />,
      '/organization/payroll/history',
    )
    await settle()

    const markPaidButton = Array.from(
      view.container.querySelectorAll('button'),
    ).find((button) => button.textContent?.trim() === 'Mark paid')
    expect(markPaidButton?.disabled).toBe(true)
    view.unmount()
  })
})
