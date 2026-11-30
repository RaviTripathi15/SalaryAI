import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './payrollApi'
import { PayrollApiError } from './payrollApi'
import {
  sampleConfiguration,
  samplePeriod,
  samplePreview,
  sampleRecord,
  sampleSegment,
  payrollPage,
} from '../test/payrollTestUtils'

const csrfMocks = vi.hoisted(() => ({
  getCsrfToken: vi.fn(),
}))

vi.mock('./organizationApi', async () => {
  const actual = await vi.importActual<typeof import('./organizationApi')>(
    './organizationApi',
  )
  return { ...actual, getCsrfToken: csrfMocks.getCsrfToken }
})

const fetchMock = vi.fn()

function jsonResponse(payload: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => payload,
  } as Response
}

const configRequest: api.SalaryConfigurationRequest = {
  employeeId: 11,
  currency: 'USD',
  paymentFrequency: 'MONTHLY',
  basicSalary: '22000.00',
  attendanceUnitsPerMonth: 22,
  effectiveFrom: '2026-01-01',
  effectiveTo: null,
  components: [{ type: 'EARNING', name: 'Allowance', amount: '1000.00' }],
}

async function expectApiError(
  operation: Promise<unknown>,
  status: number | null,
  message: string,
) {
  let captured: unknown
  try {
    await operation
  } catch (error) {
    captured = error
  }

  expect(captured).toBeInstanceOf(PayrollApiError)
  const payrollError = captured as PayrollApiError
  expect(payrollError.status).toBe(status)
  expect(payrollError.message).toBe(message)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
  csrfMocks.getCsrfToken.mockResolvedValue({
    headerName: 'X-XSRF-TOKEN',
    token: 'csrf-token',
  })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

describe('payrollApi read requests', () => {
  it('requests configurations, preview, periods, records and payslips with credentials', async () => {
    const controller = new AbortController()
    fetchMock
      .mockResolvedValueOnce(jsonResponse(payrollPage([sampleConfiguration])))
      .mockResolvedValueOnce(jsonResponse(sampleConfiguration))
      .mockResolvedValueOnce(jsonResponse(samplePreview))
      .mockResolvedValueOnce(jsonResponse(payrollPage([samplePeriod])))
      .mockResolvedValueOnce(jsonResponse(payrollPage([sampleRecord])))
      .mockResolvedValueOnce(jsonResponse(sampleRecord))

    const configurations = await api.listSalaryConfigurations(
      { employeeId: 11, page: 1, size: 10 },
      controller.signal,
    )
    await api.getSalaryConfiguration(30, controller.signal)
    await api.previewPayrollPeriod({ year: 2026, month: 6 })
    await api.listPayrollPeriods({ page: 0, size: 20 }, controller.signal)
    await api.listPayrollRecords(50, { page: 0, size: 20 }, controller.signal)
    await api.getPayrollRecord(60, controller.signal)

    expect(configurations.content).toEqual([sampleConfiguration])
    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/payroll/salary-configurations?employeeId=11&page=1&size=10',
      '/api/v1/organizations/payroll/salary-configurations/30',
      '/api/v1/organizations/payroll/periods/preview',
      '/api/v1/organizations/payroll/periods?page=0&size=20',
      '/api/v1/organizations/payroll/periods/50/records?page=0&size=20',
      '/api/v1/organizations/payroll/records/60',
    ])
    expect(fetchMock.mock.calls[0][1]).toEqual(
      expect.objectContaining({
        method: 'GET',
        credentials: 'include',
        signal: controller.signal,
      }),
    )
    expect(csrfMocks.getCsrfToken).toHaveBeenCalledTimes(1)
  })

  it('accepts numeric decimals from JSON responses', async () => {
    fetchMock.mockResolvedValue(
      jsonResponse({ ...sampleConfiguration, basicSalary: 22000 }),
    )
    const result = await api.getSalaryConfiguration(30)
    expect(result.basicSalary).toBe(22000)
  })

  it('preserves abort errors', async () => {
    const abortError = new DOMException('Aborted', 'AbortError')
    fetchMock.mockRejectedValue(abortError)
    await expect(api.getPayrollRecord(60)).rejects.toBe(abortError)
  })

  it('accepts payroll records with leave units and salary segments', async () => {
    fetchMock.mockResolvedValue(jsonResponse(sampleRecord))
    const record = await api.getPayrollRecord(60)

    expect(record.formulaVersion).toBe('2.0')
    expect(record.paidLeaveUnits).toBe('0.00')
    expect(record.unpaidLeaveUnits).toBe('0.00')
    expect(record.segments).toEqual([sampleSegment])
  })

  it('rejects payroll records with a malformed salary segment', async () => {
    const malformed = {
      ...sampleRecord,
      segments: [{ ...sampleSegment, paidLeaveUnits: 'not-a-decimal' }],
    }
    fetchMock
      .mockResolvedValueOnce(jsonResponse(malformed))
      .mockResolvedValueOnce(jsonResponse(payrollPage([malformed])))

    await expectApiError(
      api.getPayrollRecord(60),
      200,
      'Unable to load payroll information. Please try again.',
    )
    await expectApiError(
      api.listPayrollRecords(50, { page: 0, size: 20 }),
      200,
      'Unable to load payroll information. Please try again.',
    )
  })
})

describe('payrollApi mutations', () => {
  it('sends CSRF headers and JSON bodies for every write operation', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse(sampleConfiguration, 201))
      .mockResolvedValueOnce(jsonResponse(sampleConfiguration))
      .mockResolvedValueOnce(jsonResponse(sampleConfiguration))
      .mockResolvedValueOnce(jsonResponse(samplePeriod))
      .mockResolvedValueOnce(jsonResponse(samplePeriod))

    await api.createSalaryConfiguration(configRequest)
    await api.updateSalaryConfiguration(30, { version: 3, ...configRequest })
    await api.deactivateSalaryConfiguration(30, 3)
    await api.finalizePayrollPeriod({ year: 2026, month: 6 })
    await api.markPayrollPeriodPaid(50, 1)

    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/organizations/payroll/salary-configurations',
      '/api/v1/organizations/payroll/salary-configurations/30',
      '/api/v1/organizations/payroll/salary-configurations/30/deactivate',
      '/api/v1/organizations/payroll/periods/finalize',
      '/api/v1/organizations/payroll/periods/50/mark-paid',
    ])
    expect(fetchMock.mock.calls[0][1]).toEqual(
      expect.objectContaining({
        method: 'POST',
        credentials: 'include',
        headers: {
          'Content-Type': 'application/json',
          'X-XSRF-TOKEN': 'csrf-token',
        },
        body: JSON.stringify(configRequest),
      }),
    )
    expect(fetchMock.mock.calls[1][1]).toEqual(
      expect.objectContaining({
        method: 'PUT',
        body: JSON.stringify({ version: 3, ...configRequest }),
      }),
    )
    expect(fetchMock.mock.calls[4][1]).toEqual(
      expect.objectContaining({ body: JSON.stringify({ version: 1 }) }),
    )
    expect(csrfMocks.getCsrfToken).toHaveBeenCalledTimes(5)
  })

  it('sends CSRF headers for the read-only preview POST', async () => {
    fetchMock.mockResolvedValue(jsonResponse(samplePreview))
    await api.previewPayrollPeriod({ year: 2026, month: 6 })
    expect(fetchMock.mock.calls[0][1]).toEqual(
      expect.objectContaining({
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-XSRF-TOKEN': 'csrf-token',
        },
        body: JSON.stringify({ year: 2026, month: 6 }),
      }),
    )
  })
})

describe('payrollApi error handling', () => {
  it('maps session, authorization and not-found failures to safe messages', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 401))
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 403))
      .mockResolvedValueOnce(jsonResponse({ error: 'secret details' }, 404))

    await expectApiError(
      api.getPayrollRecord(60),
      401,
      'Your organization session is not active. Please sign in again.',
    )
    await expectApiError(
      api.getPayrollRecord(60),
      403,
      'This account is not authorized for the organization workspace.',
    )
    await expectApiError(
      api.getPayrollRecord(60),
      404,
      'Payroll record not found.',
    )
  })

  it('surfaces known validation and conflict messages but hides unknown details', async () => {
    fetchMock
      .mockResolvedValueOnce(
        jsonResponse(
          { error: 'Attendance must be payroll locked through the end of the period.' },
          409,
        ),
      )
      .mockResolvedValueOnce(
        jsonResponse({ error: 'Salary configuration overlaps an existing effective range.' }, 409),
      )
      .mockResolvedValueOnce(
        jsonResponse({ error: 'internal database host=secret' }, 409),
      )

    await expectApiError(
      api.finalizePayrollPeriod({ year: 2026, month: 6 }),
      409,
      'Attendance must be payroll locked through the end of the period.',
    )
    await expectApiError(
      api.createSalaryConfiguration(configRequest),
      409,
      'Salary configuration overlaps an existing effective range.',
    )
    await expectApiError(
      api.createSalaryConfiguration(configRequest),
      409,
      'Unable to save the salary configuration. Please try again.',
    )
  })

  it('maps network and CSRF failures to safe messages', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'))
    await expectApiError(
      api.getPayrollRecord(60),
      null,
      'Unable to complete the request. Please try again.',
    )

    csrfMocks.getCsrfToken.mockRejectedValueOnce(new Error('csrf unavailable'))
    await expectApiError(
      api.createSalaryConfiguration(configRequest),
      null,
      'Unable to initialize a secure request. Please try again.',
    )
  })

  it('rejects malformed successful responses', async () => {
    fetchMock.mockResolvedValue(jsonResponse({ id: 'not-a-number' }))
    await expectApiError(
      api.getSalaryConfiguration(30),
      200,
      'Unable to load payroll information. Please try again.',
    )
  })

  it.each([
    {
      operation: 'finalize',
      status: 400,
      message:
        'Payroll period contains employees with blocking validation errors. Review the preview before finalizing.',
    },
    {
      operation: 'finalize',
      status: 409,
      message: 'Finalized payroll periods cannot be changed.',
    },
    {
      operation: 'save config',
      status: 400,
      message: 'Basic salary exceeds supported precision.',
    },
    {
      operation: 'save config',
      status: 400,
      message: 'Component amount exceeds supported precision.',
    },
    {
      operation: 'save config',
      status: 409,
      message: 'Salary configuration coverage must be continuous for the period.',
    },
    {
      operation: 'save config',
      status: 409,
      message: 'Salary configuration changed. Please reload and retry.',
    },
  ])('surfaces safe $status message for $operation', async ({ operation, status, message }) => {
    fetchMock.mockResolvedValueOnce(jsonResponse({ error: message }, status))

    await expectApiError(
      operation === 'finalize'
        ? api.finalizePayrollPeriod({ year: 2026, month: 6 })
        : api.createSalaryConfiguration(configRequest),
      status,
      message,
    )
  })

  it('hides unknown finalize and save-configuration details behind operation fallbacks', async () => {
    fetchMock
      .mockResolvedValueOnce(
        jsonResponse({ error: 'db host=secret for finalize' }, 400),
      )
      .mockResolvedValueOnce(
        jsonResponse({ error: 'db host=secret for config' }, 409),
      )

    await expectApiError(
      api.finalizePayrollPeriod({ year: 2026, month: 6 }),
      400,
      'Unable to finalize the payroll period. Please try again.',
    )
    await expectApiError(
      api.createSalaryConfiguration(configRequest),
      409,
      'Unable to save the salary configuration. Please try again.',
    )
  })
})
