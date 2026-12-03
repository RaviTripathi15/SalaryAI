import { getCsrfToken } from './organizationApi'
import { isAbortError } from '../utils/attendanceUi'
import { apiUrl } from './apiBase'

const API_BASE_URL = apiUrl('/api/v1/organizations/payroll')

const SESSION_FAILURE_MESSAGE =
  'Your organization session is not active. Please sign in again.'
const FORBIDDEN_MESSAGE =
  'This account is not authorized for the organization workspace.'
const NOT_FOUND_MESSAGE = 'Payroll record not found.'
const STALE_MESSAGE = 'Salary configuration changed. Please reload and retry.'
const INVALID_REQUEST_MESSAGE = 'Invalid request.'
const UNEXPECTED_MESSAGE = 'An unexpected error occurred.'
const CSRF_FAILURE_MESSAGE =
  'Unable to initialize a secure request. Please try again.'
const NETWORK_FAILURE_MESSAGE =
  'Unable to complete the request. Please try again.'
const LOAD_FAILURE_MESSAGE =
  'Unable to load payroll information. Please try again.'
const PREVIEW_FAILURE_MESSAGE =
  'Unable to calculate the payroll preview. Please try again.'
const SAVE_FAILURE_MESSAGE =
  'Unable to save the salary configuration. Please try again.'
const FINALIZE_FAILURE_MESSAGE =
  'Unable to finalize the payroll period. Please try again.'
const DECISION_FAILURE_MESSAGE =
  'Unable to update the payroll period. Please try again.'

/**
 * Only these server messages may be shown. Everything else is replaced with a
 * page-level fallback so raw backend, database, or environment text is never
 * rendered.
 */
const SAFE_MESSAGES = new Set([
  SESSION_FAILURE_MESSAGE,
  FORBIDDEN_MESSAGE,
  NOT_FOUND_MESSAGE,
  STALE_MESSAGE,
  'Payroll period changed. Please reload and retry.',
  INVALID_REQUEST_MESSAGE,
  UNEXPECTED_MESSAGE,
  'Payroll record was not found.',
  'Payroll access is not allowed for this session.',
  'Invalid payroll year or month.',
  'Invalid pagination parameters.',
  'Employee is required.',
  'Salary configuration details are required.',
  'Invalid salary configuration id.',
  'Payment frequency is required.',
  'Attendance units per month is required.',
  'Attendance units per month must be between 1 and 31.',
  'Effective from is required.',
  'Effective to is required.',
  'Effective from must be between 2000-01-01 and 2100-12-31.',
  'Effective to must be between 2000-01-01 and 2100-12-31.',
  'Effective to must not be before effective from.',
  'Currency must be a three-letter code.',
  'Basic salary must not be negative.',
  'Basic salary must have at most two decimal places.',
  'Component type is required.',
  'Component name is required.',
  'Component name must be between 1 and 100 characters.',
  'Component amount must not be negative.',
  'Component amount must have at most two decimal places.',
  'Duplicate component names are not allowed for the same type.',
  'A salary configuration can have at most 50 components.',
  'Salary configuration overlaps an existing effective range.',
  'Salary configuration conflicts with an existing record.',
  'Attendance settings are required before payroll can be calculated.',
  'Payroll periods support at most 1000 employees.',
  'Payroll period is already finalized.',
  'Attendance must be payroll locked through the end of the period.',
  'Payroll period contains employees with missing or conflicting salary configuration. Review the preview before finalizing.',
  'Payroll period contains employees with blocking validation errors. Review the preview before finalizing.',
  'Finalized payroll periods cannot be changed.',
  'Basic salary exceeds supported precision.',
  'Component amount exceeds supported precision.',
  'Salary configuration coverage must be continuous for the period.',
  'Only finalized payroll periods can be marked paid.',
  'Payroll period conflicts with an existing record.',
])

export type PaymentFrequency = 'MONTHLY'
export type SalaryComponentType = 'EARNING' | 'DEDUCTION'
export type PayrollStatus = 'DRAFT' | 'FINALIZED' | 'PAID'

/** Decimal values remain strings when possible so money never uses float math. */
export type Decimal = string | number

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

export interface SalaryComponentRequest {
  type: SalaryComponentType
  name: string
  amount: string
}

export interface SalaryComponentResponse {
  id: number
  type: SalaryComponentType
  name: string
  amount: Decimal
}

export interface SalaryConfigurationRequest {
  employeeId: number
  currency: string
  paymentFrequency: PaymentFrequency
  basicSalary: string
  attendanceUnitsPerMonth: number
  effectiveFrom: string
  effectiveTo: string | null
  components: SalaryComponentRequest[]
}

export interface SalaryConfigurationUpdateRequest {
  version: number
  currency: string
  paymentFrequency: PaymentFrequency
  basicSalary: string
  attendanceUnitsPerMonth: number
  effectiveFrom: string
  effectiveTo: string | null
  components: SalaryComponentRequest[]
}

export interface SalaryConfigurationResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  currency: string
  paymentFrequency: PaymentFrequency
  basicSalary: Decimal
  attendanceUnitsPerMonth: number
  effectiveFrom: string
  effectiveTo: string | null
  active: boolean
  version: number
  components: SalaryComponentResponse[]
}

export interface SalaryConfigurationParams {
  employeeId?: number | null
  page: number
  size: number
}

export interface PayrollPeriodRequest {
  year: number
  month: number
}

export interface PayrollCalculationLineResponse {
  type: SalaryComponentType
  name: string
  amount: Decimal
}

export interface PayrollEmployeePreviewResponse {
  employeeId: number
  employeeCode: string
  employeeName: string
  status: string
  currency: string
  basicSalary: Decimal
  attendanceUnitsPerMonth: number
  payableUnits: Decimal
  unpaidAbsenceUnits: Decimal
  totalEarnings: Decimal
  grossAmount: Decimal
  unpaidAbsenceDeduction: Decimal
  totalDeductions: Decimal
  netAmount: Decimal
  statusCounts: Record<string, number>
  lines: PayrollCalculationLineResponse[]
  warnings: string[]
  errors: string[]
}

export interface PayrollPreviewResponse {
  year: number
  month: number
  formulaVersion: string
  formulaDescription: string
  attendancePayrollLockThrough: string | null
  employeeCount: number
  employees: PayrollEmployeePreviewResponse[]
  periodWarnings: string[]
}

export interface PayrollPeriodResponse {
  id: number
  year: number
  month: number
  status: PayrollStatus
  employeeCount: number
  netTotal: Decimal
  finalizedAt: string | null
  finalizedBy: string | null
  markedPaidAt: string | null
  markedPaidBy: string | null
  version: number
}

export interface PayrollSegmentResponse {
  sequence: number
  from: string
  to: string
  salaryConfigurationId: number
  salaryConfigurationVersion: number
  salaryEffectiveFrom: string
  salaryEffectiveTo: string | null
  currency: string
  attendanceUnitsPerMonth: number
  monthlyBasicSalary: Decimal
  chargeableUnits: Decimal
  payableUnits: Decimal
  unpaidAbsenceUnits: Decimal
  paidLeaveUnits: Decimal
  unpaidLeaveUnits: Decimal
  basicSalary: Decimal
  totalEarnings: Decimal
  grossAmount: Decimal
  unpaidAbsenceDeduction: Decimal
  totalDeductions: Decimal
  netAmount: Decimal
  warnings: string[]
  errors: string[]
}

export interface PayrollRecordResponse {
  id: number
  periodId: number
  year: number
  month: number
  employeeId: number
  employeeCode: string
  employeeName: string
  status: PayrollStatus
  currency: string
  formulaVersion: string
  salaryEffectiveFrom: string
  salaryEffectiveTo: string | null
  attendancePayrollLockThrough: string | null
  basicSalary: Decimal
  attendanceUnitsPerMonth: number
  payableUnits: Decimal
  unpaidAbsenceUnits: Decimal
  paidLeaveUnits: Decimal
  unpaidLeaveUnits: Decimal
  totalEarnings: Decimal
  grossAmount: Decimal
  unpaidAbsenceDeduction: Decimal
  totalDeductions: Decimal
  netAmount: Decimal
  lines: PayrollCalculationLineResponse[]
  segments: PayrollSegmentResponse[]
  warnings: string[]
}

export interface PaginationParams {
  page: number
  size: number
}

// Carries only a safe message and the status needed by the pages.
export class PayrollApiError extends Error {
  readonly status: number | null

  constructor(status: number | null, message: string) {
    super(message)
    this.name = 'PayrollApiError'
    this.status = status
  }
}

export function isSafePayrollMessage(message: string): boolean {
  return SAFE_MESSAGES.has(message.trim())
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

function isInteger(value: unknown): value is number {
  return isNumber(value) && Number.isInteger(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0
}

function isNullableString(value: unknown): value is string | null {
  return value === null || typeof value === 'string'
}

function isBoolean(value: unknown): value is boolean {
  return typeof value === 'boolean'
}

function isDecimal(value: unknown): value is Decimal {
  if (isNumber(value)) return true
  return (
    typeof value === 'string' &&
    /^-?(?:\d+\.?\d*|\.\d+)$/.test(value.trim())
  )
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item) => typeof item === 'string')
}

function isStatusCounts(value: unknown): value is Record<string, number> {
  return (
    isRecord(value) &&
    Object.values(value).every(
      (count) => isInteger(count) && (count as number) >= 0,
    )
  )
}

function isPageResponse<T>(
  value: unknown,
  isItem: (item: unknown) => item is T,
): value is PageResponse<T> {
  if (!isRecord(value)) return false

  return (
    Array.isArray(value.content) &&
    value.content.every(isItem) &&
    isInteger(value.page) &&
    isInteger(value.size) &&
    isInteger(value.totalElements) &&
    isInteger(value.totalPages) &&
    isBoolean(value.first) &&
    isBoolean(value.last)
  )
}

function isSalaryComponentType(
  value: unknown,
): value is SalaryComponentType {
  return value === 'EARNING' || value === 'DEDUCTION'
}

function isPaymentFrequency(value: unknown): value is PaymentFrequency {
  return value === 'MONTHLY'
}

function isPayrollStatus(value: unknown): value is PayrollStatus {
  return value === 'DRAFT' || value === 'FINALIZED' || value === 'PAID'
}

function isSalaryComponentResponse(
  value: unknown,
): value is SalaryComponentResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.id) &&
    isSalaryComponentType(value.type) &&
    isString(value.name) &&
    isDecimal(value.amount)
  )
}

function isSalaryConfigurationResponse(
  value: unknown,
): value is SalaryConfigurationResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.id) &&
    isInteger(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isString(value.currency) &&
    isPaymentFrequency(value.paymentFrequency) &&
    isDecimal(value.basicSalary) &&
    isInteger(value.attendanceUnitsPerMonth) &&
    isString(value.effectiveFrom) &&
    isNullableString(value.effectiveTo) &&
    isBoolean(value.active) &&
    isInteger(value.version) &&
    Array.isArray(value.components) &&
    value.components.every(isSalaryComponentResponse)
  )
}

function isCalculationLine(
  value: unknown,
): value is PayrollCalculationLineResponse {
  if (!isRecord(value)) return false

  return (
    isSalaryComponentType(value.type) &&
    isString(value.name) &&
    isDecimal(value.amount)
  )
}

function isPayrollSegmentResponse(
  value: unknown,
): value is PayrollSegmentResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.sequence) &&
    isString(value.from) &&
    isString(value.to) &&
    isInteger(value.salaryConfigurationId) &&
    isInteger(value.salaryConfigurationVersion) &&
    isString(value.salaryEffectiveFrom) &&
    isNullableString(value.salaryEffectiveTo) &&
    isString(value.currency) &&
    isInteger(value.attendanceUnitsPerMonth) &&
    isDecimal(value.monthlyBasicSalary) &&
    isDecimal(value.chargeableUnits) &&
    isDecimal(value.payableUnits) &&
    isDecimal(value.unpaidAbsenceUnits) &&
    isDecimal(value.paidLeaveUnits) &&
    isDecimal(value.unpaidLeaveUnits) &&
    isDecimal(value.basicSalary) &&
    isDecimal(value.totalEarnings) &&
    isDecimal(value.grossAmount) &&
    isDecimal(value.unpaidAbsenceDeduction) &&
    isDecimal(value.totalDeductions) &&
    isDecimal(value.netAmount) &&
    isStringArray(value.warnings) &&
    isStringArray(value.errors)
  )
}

function isPayrollEmployeePreview(
  value: unknown,
): value is PayrollEmployeePreviewResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isString(value.status) &&
    isString(value.currency) &&
    isDecimal(value.basicSalary) &&
    isInteger(value.attendanceUnitsPerMonth) &&
    isDecimal(value.payableUnits) &&
    isDecimal(value.unpaidAbsenceUnits) &&
    isDecimal(value.totalEarnings) &&
    isDecimal(value.grossAmount) &&
    isDecimal(value.unpaidAbsenceDeduction) &&
    isDecimal(value.totalDeductions) &&
    isDecimal(value.netAmount) &&
    isStatusCounts(value.statusCounts) &&
    Array.isArray(value.lines) &&
    value.lines.every(isCalculationLine) &&
    isStringArray(value.warnings) &&
    isStringArray(value.errors)
  )
}

function isPayrollPreviewResponse(
  value: unknown,
): value is PayrollPreviewResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.year) &&
    isInteger(value.month) &&
    isString(value.formulaVersion) &&
    isString(value.formulaDescription) &&
    isNullableString(value.attendancePayrollLockThrough) &&
    isInteger(value.employeeCount) &&
    Array.isArray(value.employees) &&
    value.employees.every(isPayrollEmployeePreview) &&
    isStringArray(value.periodWarnings)
  )
}

function isPayrollPeriodResponse(value: unknown): value is PayrollPeriodResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.id) &&
    isInteger(value.year) &&
    isInteger(value.month) &&
    isPayrollStatus(value.status) &&
    isInteger(value.employeeCount) &&
    isDecimal(value.netTotal) &&
    isNullableString(value.finalizedAt) &&
    isNullableString(value.finalizedBy) &&
    isNullableString(value.markedPaidAt) &&
    isNullableString(value.markedPaidBy) &&
    isInteger(value.version)
  )
}

function isPayrollRecordResponse(
  value: unknown,
): value is PayrollRecordResponse {
  if (!isRecord(value)) return false

  return (
    isInteger(value.id) &&
    isInteger(value.periodId) &&
    isInteger(value.year) &&
    isInteger(value.month) &&
    isInteger(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isPayrollStatus(value.status) &&
    isString(value.currency) &&
    isString(value.formulaVersion) &&
    isString(value.salaryEffectiveFrom) &&
    isNullableString(value.salaryEffectiveTo) &&
    isNullableString(value.attendancePayrollLockThrough) &&
    isDecimal(value.basicSalary) &&
    isInteger(value.attendanceUnitsPerMonth) &&
    isDecimal(value.payableUnits) &&
    isDecimal(value.unpaidAbsenceUnits) &&
    isDecimal(value.paidLeaveUnits) &&
    isDecimal(value.unpaidLeaveUnits) &&
    isDecimal(value.totalEarnings) &&
    isDecimal(value.grossAmount) &&
    isDecimal(value.unpaidAbsenceDeduction) &&
    isDecimal(value.totalDeductions) &&
    isDecimal(value.netAmount) &&
    Array.isArray(value.lines) &&
    value.lines.every(isCalculationLine) &&
    Array.isArray(value.segments) &&
    value.segments.every(isPayrollSegmentResponse) &&
    isStringArray(value.warnings)
  )
}

async function readError(response: Response, fallback: string): Promise<PayrollApiError> {
  let serverMessage = ''

  try {
    const body: unknown = await response.json()
    if (isRecord(body) && typeof body.error === 'string') {
      serverMessage = body.error.trim()
    }
  } catch {
    // A non-JSON error body must never be displayed to the user.
  }

  if (response.status === 401) {
    return new PayrollApiError(401, SESSION_FAILURE_MESSAGE)
  }

  if (response.status === 403) {
    return new PayrollApiError(403, FORBIDDEN_MESSAGE)
  }

  if (response.status === 404) {
    return new PayrollApiError(404, NOT_FOUND_MESSAGE)
  }

  if (
    (response.status === 400 || response.status === 409) &&
    isSafePayrollMessage(serverMessage)
  ) {
    return new PayrollApiError(response.status, serverMessage)
  }

  return new PayrollApiError(response.status, fallback)
}

async function csrfHeaders(): Promise<Record<string, string>> {
  try {
    const csrf = await getCsrfToken(CSRF_FAILURE_MESSAGE)
    return { [csrf.headerName]: csrf.token }
  } catch {
    throw new PayrollApiError(null, CSRF_FAILURE_MESSAGE)
  }
}

function queryString(
  params: Record<string, string | number | null | undefined>,
): string {
  const query = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value !== null && value !== undefined && value !== '') {
      query.set(key, String(value))
    }
  })
  return query.toString()
}

async function request<T>(
  path: string,
  init: RequestInit,
  fallback: string,
  isResponse: (value: unknown) => value is T,
): Promise<T> {
  let response: Response

  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      credentials: 'include',
      ...init,
    })
  } catch (error) {
    if (isAbortError(error)) throw error
    throw new PayrollApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, fallback)
  }

  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    throw new PayrollApiError(response.status, fallback)
  }

  if (!isResponse(payload)) {
    throw new PayrollApiError(response.status, fallback)
  }

  return payload
}

async function mutate<T>(
  path: string,
  method: 'POST' | 'PUT',
  body: unknown,
  fallback: string,
  isResponse: (value: unknown) => value is T,
): Promise<T> {
  const headers = await csrfHeaders()
  return request(
    path,
    {
      method,
      headers: {
        'Content-Type': 'application/json',
        ...headers,
      },
      body: JSON.stringify(body),
    },
    fallback,
    isResponse,
  )
}

export function listSalaryConfigurations(
  params: SalaryConfigurationParams,
  signal?: AbortSignal,
): Promise<PageResponse<SalaryConfigurationResponse>> {
  const query = queryString({
    employeeId: params.employeeId,
    page: params.page,
    size: params.size,
  })
  return request(
    `/salary-configurations?${query}`,
    { method: 'GET', signal },
    LOAD_FAILURE_MESSAGE,
    (value) => isPageResponse(value, isSalaryConfigurationResponse),
  )
}

export function getSalaryConfiguration(
  configurationId: number,
  signal?: AbortSignal,
): Promise<SalaryConfigurationResponse> {
  return request(
    `/salary-configurations/${configurationId}`,
    { method: 'GET', signal },
    LOAD_FAILURE_MESSAGE,
    isSalaryConfigurationResponse,
  )
}

export function createSalaryConfiguration(
  requestBody: SalaryConfigurationRequest,
): Promise<SalaryConfigurationResponse> {
  return mutate(
    '/salary-configurations',
    'POST',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isSalaryConfigurationResponse,
  )
}

export function updateSalaryConfiguration(
  configurationId: number,
  requestBody: SalaryConfigurationUpdateRequest,
): Promise<SalaryConfigurationResponse> {
  return mutate(
    `/salary-configurations/${configurationId}`,
    'PUT',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isSalaryConfigurationResponse,
  )
}

export function deactivateSalaryConfiguration(
  configurationId: number,
  version: number,
): Promise<SalaryConfigurationResponse> {
  return mutate(
    `/salary-configurations/${configurationId}/deactivate`,
    'POST',
    { version },
    DECISION_FAILURE_MESSAGE,
    isSalaryConfigurationResponse,
  )
}

export function previewPayrollPeriod(
  requestBody: PayrollPeriodRequest,
): Promise<PayrollPreviewResponse> {
  return mutate(
    '/periods/preview',
    'POST',
    requestBody,
    PREVIEW_FAILURE_MESSAGE,
    isPayrollPreviewResponse,
  )
}

export function finalizePayrollPeriod(
  requestBody: PayrollPeriodRequest,
): Promise<PayrollPeriodResponse> {
  return mutate(
    '/periods/finalize',
    'POST',
    requestBody,
    FINALIZE_FAILURE_MESSAGE,
    isPayrollPeriodResponse,
  )
}

export function listPayrollPeriods(
  params: PaginationParams,
  signal?: AbortSignal,
): Promise<PageResponse<PayrollPeriodResponse>> {
  const query = queryString({ page: params.page, size: params.size })
  return request(
    `/periods?${query}`,
    { method: 'GET', signal },
    LOAD_FAILURE_MESSAGE,
    (value) => isPageResponse(value, isPayrollPeriodResponse),
  )
}

export function listPayrollRecords(
  periodId: number,
  params: PaginationParams,
  signal?: AbortSignal,
): Promise<PageResponse<PayrollRecordResponse>> {
  const query = queryString({ page: params.page, size: params.size })
  return request(
    `/periods/${periodId}/records?${query}`,
    { method: 'GET', signal },
    LOAD_FAILURE_MESSAGE,
    (value) => isPageResponse(value, isPayrollRecordResponse),
  )
}

export function markPayrollPeriodPaid(
  periodId: number,
  version: number,
): Promise<PayrollPeriodResponse> {
  return mutate(
    `/periods/${periodId}/mark-paid`,
    'POST',
    { version },
    DECISION_FAILURE_MESSAGE,
    isPayrollPeriodResponse,
  )
}

export function getPayrollRecord(
  recordId: number,
  signal?: AbortSignal,
): Promise<PayrollRecordResponse> {
  return request(
    `/records/${recordId}`,
    { method: 'GET', signal },
    LOAD_FAILURE_MESSAGE,
    isPayrollRecordResponse,
  )
}
