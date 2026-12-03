import { isAbortError } from '../utils/attendanceUi'
import {
  isValidDateRange,
  isValidIsoDate,
  isValidYearMonth,
} from '../utils/reportingUi'
import { apiUrl } from './apiBase'

const API_BASE_URL = apiUrl('/api/v1/organizations/reports')

const SESSION_FAILURE_MESSAGE =
  'Your organization session is not active. Please sign in again.'
const FORBIDDEN_MESSAGE =
  'This account is not authorized for the organization workspace.'
const NOT_FOUND_MESSAGE = 'Report not found.'
const INVALID_REQUEST_MESSAGE = 'Invalid request.'
const NETWORK_FAILURE_MESSAGE =
  'Unable to complete the request. Please try again.'
const LOAD_FAILURE_MESSAGE =
  'Unable to load reporting information. Please try again.'
const EXPORT_FAILURE_MESSAGE =
  'Unable to export the report. Please try again.'

const SAFE_MESSAGES = new Set([
  SESSION_FAILURE_MESSAGE,
  FORBIDDEN_MESSAGE,
  NOT_FOUND_MESSAGE,
  INVALID_REQUEST_MESSAGE,
  'Invalid page index.',
  'Page size must be between 1 and 100.',
  'Invalid year or month.',
  'Invalid date range.',
  'From date must not be after to date.',
  'From year/month must not be after to year/month.',
  'Report type is not supported.',
  'Employee status is invalid.',
  'Attendance status is invalid.',
  'Report result is too large. Narrow the filters and retry.',
])

export type ReportEmployeeStatus = 'ACTIVE' | 'INACTIVE'
export type ReportAttendanceStatus =
  | 'PRESENT'
  | 'ABSENT'
  | 'LATE'
  | 'HALF_DAY'
  | 'INCOMPLETE'
  | 'ON_LEAVE'
  | 'HOLIDAY'
  | 'WEEK_OFF'
export type ReportPayrollStatus = 'DRAFT' | 'FINALIZED' | 'PAID'
export type ReportPayrollComponentType = 'EARNING' | 'DEDUCTION'
export type ReportExportType = 'employees' | 'attendance' | 'payroll'

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

export interface EmployeeSummaryReport {
  totalEmployees: number
  activeEmployees: number
  inactiveEmployees: number
}

export interface DepartmentEmployeeReport {
  department: string | null
  total: number
  active: number
  inactive: number
}

export interface EmployeeReportRow {
  id: number
  employeeCode: string
  fullName: string
  workEmail: string
  department: string | null
  designation: string | null
  employmentStatus: ReportEmployeeStatus
  joiningDate: string
}

export interface AttendanceSummaryReport {
  fromDate: string
  toDate: string
  totalRecords: number
  PRESENT: number
  ABSENT: number
  LATE: number
  HALF_DAY: number
  INCOMPLETE: number
  ON_LEAVE: number
  HOLIDAY: number
  WEEK_OFF: number
  attendancePercentage: number | null
  statusFilter: string | null
  unfilteredTotalRecords: number
  chargeableDays: number
  presentEquivalentDays: number
  derivedAbsentDays: number
}

export interface DailyAttendanceReportRow {
  workDate: string
  employeeCode: string
  fullName: string
  status: ReportAttendanceStatus
  workedMinutes: number
  lateMinutes: number
  breakMinutes: number
  calculationPolicy: string
}

export interface MonthlyAttendanceReport {
  year: number
  month: number
  employeeId: number | null
  totalDays: number
  statusCounts: Partial<Record<ReportAttendanceStatus, number>>
  presentDays: number
  lateDays: number
  incompleteDays: number
}

export interface PayrollSummaryReport {
  year: number
  month: number
  periodStatus: string | null
  draftPeriod: boolean
  employeeCount: number
  grossTotal: string
  deductionsTotal: string
  netTotal: string
  statusCounts: {
    FINALIZED: number
    PAID: number
  }
}

export interface PayrollRecordReportRow {
  employeeCode: string
  employeeName: string
  status: ReportPayrollStatus
  grossAmount: string
  totalDeductions: string
  netAmount: string
  currency: string
  payrollPeriodStatus: string
}

export interface PayrollComponentReportRow {
  type: ReportPayrollComponentType
  name: string
  amount: string
  count: number
}

export interface PayrollHistoryReportRow {
  year: number
  month: number
  status: ReportPayrollStatus
  employeeCount: number
  netTotal: string
}

export interface EmployeeReportParams {
  search?: string
  status?: ReportEmployeeStatus | ''
  department?: string
  fromDate?: string
  toDate?: string
  page: number
  size: number
}

export interface AttendanceSummaryParams {
  fromDate?: string
  toDate?: string
  employeeId?: number | null
  status?: ReportAttendanceStatus | ''
}

export interface AttendanceDailyParams extends AttendanceSummaryParams {
  page: number
  size: number
}

export interface AttendanceMonthlyParams {
  year: number
  month: number
  employeeId?: number | null
}

export interface PayrollSummaryParams {
  year: number
  month: number
}

export interface PayrollRecordsParams extends PayrollSummaryParams {
  page: number
  size: number
}

export interface PayrollHistoryParams {
  fromYear?: number | null
  fromMonth?: number | null
  toYear?: number | null
  toMonth?: number | null
  page: number
  size: number
}

export class ReportingApiError extends Error {
  readonly status: number | null

  constructor(status: number | null, message: string) {
    super(message)
    this.name = 'ReportingApiError'
    this.status = status
  }
}

export function isSafeReportingMessage(message: string): boolean {
  return SAFE_MESSAGES.has(message.trim())
}

function validateDateFilters(fromDate?: string, toDate?: string): void {
  if (
    (fromDate && !isValidIsoDate(fromDate)) ||
    (toDate && !isValidIsoDate(toDate))
  ) {
    throw new ReportingApiError(400, 'Invalid date range.')
  }
  if (!isValidDateRange(fromDate ?? '', toDate ?? '')) {
    throw new ReportingApiError(400, 'From date must not be after to date.')
  }
}

function validateEmployeeId(employeeId?: number | null): void {
  if (
    employeeId !== undefined &&
    employeeId !== null &&
    (!Number.isInteger(employeeId) || employeeId <= 0)
  ) {
    throw new ReportingApiError(400, INVALID_REQUEST_MESSAGE)
  }
}

function validateYearMonth(year: number, month: number): void {
  if (!isValidYearMonth(year, month)) {
    throw new ReportingApiError(400, 'Invalid year or month.')
  }
}

function hasValidYearMonth(
  params: Record<string, string | number | null | undefined>,
): boolean {
  return (
    typeof params.year === 'number' &&
    typeof params.month === 'number' &&
    isValidYearMonth(params.year, params.month)
  )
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

function isNonNegativeInteger(value: unknown): value is number {
  return isInteger(value) && value >= 0
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNonBlankString(value: unknown): value is string {
  return isString(value) && value.trim().length > 0
}

function isNullableString(value: unknown): value is string | null {
  return value === null || isString(value)
}

function isBoolean(value: unknown): value is boolean {
  return typeof value === 'boolean'
}

function isDateString(value: unknown): value is string {
  return isString(value) && /^\d{4}-\d{2}-\d{2}$/.test(value)
}

function isDecimalString(value: unknown): value is string {
  return isString(value) && /^-?(?:\d+\.?\d*|\.\d+)$/.test(value.trim())
}

function isEmployeeStatus(value: unknown): value is ReportEmployeeStatus {
  return value === 'ACTIVE' || value === 'INACTIVE'
}

function isAttendanceStatus(value: unknown): value is ReportAttendanceStatus {
  return (
    value === 'PRESENT' ||
    value === 'ABSENT' ||
    value === 'LATE' ||
    value === 'HALF_DAY' ||
    value === 'INCOMPLETE' ||
    value === 'ON_LEAVE' ||
    value === 'HOLIDAY' ||
    value === 'WEEK_OFF'
  )
}

function isPayrollStatus(value: unknown): value is ReportPayrollStatus {
  return value === 'DRAFT' || value === 'FINALIZED' || value === 'PAID'
}

function isPayrollComponentType(
  value: unknown,
): value is ReportPayrollComponentType {
  return value === 'EARNING' || value === 'DEDUCTION'
}

function isPage<T>(
  value: unknown,
  isItem: (item: unknown) => item is T,
): value is PageResponse<T> {
  if (!isRecord(value) || !Array.isArray(value.content)) return false
  return (
    value.content.every(isItem) &&
    isInteger(value.page) &&
    isInteger(value.size) &&
    isNonNegativeInteger(value.totalElements) &&
    isInteger(value.totalPages) &&
    isBoolean(value.first) &&
    isBoolean(value.last)
  )
}

function isEmployeeSummary(value: unknown): value is EmployeeSummaryReport {
  return (
    isRecord(value) &&
    isNonNegativeInteger(value.totalEmployees) &&
    isNonNegativeInteger(value.activeEmployees) &&
    isNonNegativeInteger(value.inactiveEmployees)
  )
}

function isDepartmentReport(
  value: unknown,
): value is DepartmentEmployeeReport {
  return (
    isRecord(value) &&
    isNullableString(value.department) &&
    isNonNegativeInteger(value.total) &&
    isNonNegativeInteger(value.active) &&
    isNonNegativeInteger(value.inactive)
  )
}

function isEmployeeReportRow(value: unknown): value is EmployeeReportRow {
  return (
    isRecord(value) &&
    isInteger(value.id) &&
    isNonBlankString(value.employeeCode) &&
    isNonBlankString(value.fullName) &&
    isNonBlankString(value.workEmail) &&
    isNullableString(value.department) &&
    isNullableString(value.designation) &&
    isEmployeeStatus(value.employmentStatus) &&
    isDateString(value.joiningDate)
  )
}

function isAttendanceSummary(
  value: unknown,
): value is AttendanceSummaryReport {
  return (
    isRecord(value) &&
    isDateString(value.fromDate) &&
    isDateString(value.toDate) &&
    isNonNegativeInteger(value.totalRecords) &&
    isNonNegativeInteger(value.PRESENT) &&
    isNonNegativeInteger(value.ABSENT) &&
    isNonNegativeInteger(value.LATE) &&
    isNonNegativeInteger(value.HALF_DAY) &&
    isNonNegativeInteger(value.INCOMPLETE) &&
    isNonNegativeInteger(value.ON_LEAVE) &&
    isNonNegativeInteger(value.HOLIDAY) &&
    isNonNegativeInteger(value.WEEK_OFF) &&
    (value.attendancePercentage === null ||
      isNumber(value.attendancePercentage)) &&
    (value.statusFilter === null || isString(value.statusFilter)) &&
    isNonNegativeInteger(value.unfilteredTotalRecords) &&
    isNonNegativeInteger(value.chargeableDays) &&
    isNonNegativeInteger(value.presentEquivalentDays) &&
    isNonNegativeInteger(value.derivedAbsentDays)
  )
}

function isDailyAttendanceRow(
  value: unknown,
): value is DailyAttendanceReportRow {
  return (
    isRecord(value) &&
    isDateString(value.workDate) &&
    isNonBlankString(value.employeeCode) &&
    isNonBlankString(value.fullName) &&
    isAttendanceStatus(value.status) &&
    isInteger(value.workedMinutes) &&
    isInteger(value.lateMinutes) &&
    isInteger(value.breakMinutes) &&
    isNonBlankString(value.calculationPolicy)
  )
}

function isMonthlyAttendance(
  value: unknown,
): value is MonthlyAttendanceReport {
  if (!isRecord(value) || !isRecord(value.statusCounts)) return false
  return (
    isInteger(value.year) &&
    isInteger(value.month) &&
    (value.employeeId === null || isInteger(value.employeeId)) &&
    isNonNegativeInteger(value.totalDays) &&
    isNonNegativeInteger(value.presentDays) &&
    isNonNegativeInteger(value.lateDays) &&
    isNonNegativeInteger(value.incompleteDays)
  )
}

function isPayrollSummary(value: unknown): value is PayrollSummaryReport {
  if (!isRecord(value) || !isRecord(value.statusCounts)) return false
  const counts = value.statusCounts
  return (
    isInteger(value.year) &&
    isInteger(value.month) &&
    isNullableString(value.periodStatus) &&
    isBoolean(value.draftPeriod) &&
    isNonNegativeInteger(value.employeeCount) &&
    isDecimalString(value.grossTotal) &&
    isDecimalString(value.deductionsTotal) &&
    isDecimalString(value.netTotal) &&
    isNonNegativeInteger(counts.FINALIZED) &&
    isNonNegativeInteger(counts.PAID)
  )
}

function isPayrollRecordReportRow(
  value: unknown,
): value is PayrollRecordReportRow {
  return (
    isRecord(value) &&
    isNonBlankString(value.employeeCode) &&
    isNonBlankString(value.employeeName) &&
    isPayrollStatus(value.status) &&
    isDecimalString(value.grossAmount) &&
    isDecimalString(value.totalDeductions) &&
    isDecimalString(value.netAmount) &&
    isNonBlankString(value.currency) &&
    isNonBlankString(value.payrollPeriodStatus)
  )
}

function isPayrollComponentRow(
  value: unknown,
): value is PayrollComponentReportRow {
  return (
    isRecord(value) &&
    isPayrollComponentType(value.type) &&
    isNonBlankString(value.name) &&
    isDecimalString(value.amount) &&
    isNonNegativeInteger(value.count)
  )
}

function isPayrollHistoryRow(
  value: unknown,
): value is PayrollHistoryReportRow {
  return (
    isRecord(value) &&
    isInteger(value.year) &&
    isInteger(value.month) &&
    isPayrollStatus(value.status) &&
    isNonNegativeInteger(value.employeeCount) &&
    isDecimalString(value.netTotal)
  )
}

function isArrayOf<T>(isItem: (item: unknown) => item is T) {
  return (value: unknown): value is T[] =>
    Array.isArray(value) && value.every(isItem)
}

async function readError(
  response: Response,
  fallback: string,
): Promise<ReportingApiError> {
  let serverMessage = ''
  try {
    const body: unknown = await response.json()
    if (isRecord(body) && typeof body.error === 'string') {
      serverMessage = body.error.trim()
    }
  } catch {
    // Ignore non-JSON error bodies.
  }

  if (response.status === 401) {
    return new ReportingApiError(401, SESSION_FAILURE_MESSAGE)
  }
  if (response.status === 403) {
    return new ReportingApiError(403, FORBIDDEN_MESSAGE)
  }
  if (response.status === 404) {
    return new ReportingApiError(404, NOT_FOUND_MESSAGE)
  }
  if (
    (response.status === 400 || response.status === 409) &&
    isSafeReportingMessage(serverMessage)
  ) {
    return new ReportingApiError(response.status, serverMessage)
  }
  return new ReportingApiError(response.status, fallback)
}

function buildQuery(
  params: Record<string, string | number | null | undefined>,
): string {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue
    if (typeof value === 'number' && !Number.isFinite(value)) continue
    const text = String(value).trim()
    if (text.length > 0) query.set(key, text)
  }
  const encoded = query.toString()
  return encoded.length > 0 ? `?${encoded}` : ''
}

async function request<T>(
  path: string,
  signal: AbortSignal | undefined,
  fallback: string,
  isResponse: (value: unknown) => value is T,
): Promise<T> {
  let response: Response
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      method: 'GET',
      credentials: 'include',
      signal,
    })
  } catch (error) {
    if (isAbortError(error)) throw error
    throw new ReportingApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, fallback)
  }

  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    throw new ReportingApiError(response.status, fallback)
  }

  if (!isResponse(payload)) {
    throw new ReportingApiError(response.status, fallback)
  }

  return payload
}

export function getEmployeeSummary(
  signal?: AbortSignal,
): Promise<EmployeeSummaryReport> {
  return request('/employees/summary', signal, LOAD_FAILURE_MESSAGE, isEmployeeSummary)
}

export function getEmployeeDepartmentReport(
  signal?: AbortSignal,
): Promise<DepartmentEmployeeReport[]> {
  return request(
    '/employees/departments',
    signal,
    LOAD_FAILURE_MESSAGE,
    isArrayOf(isDepartmentReport),
  )
}

export async function listEmployeeReport(
  params: EmployeeReportParams,
  signal?: AbortSignal,
): Promise<PageResponse<EmployeeReportRow>> {
  validateDateFilters(params.fromDate, params.toDate)
  return request(
    `/employees${buildQuery({
      search: params.search,
      status: params.status || undefined,
      department: params.department,
      fromDate: params.fromDate,
      toDate: params.toDate,
      page: params.page,
      size: params.size,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isEmployeeReportRow),
  )
}

export async function getAttendanceSummary(
  params: AttendanceSummaryParams,
  signal?: AbortSignal,
): Promise<AttendanceSummaryReport> {
  validateDateFilters(params.fromDate, params.toDate)
  validateEmployeeId(params.employeeId)
  return request(
    `/attendance/summary${buildQuery({
      fromDate: params.fromDate,
      toDate: params.toDate,
      employeeId: params.employeeId,
      status: params.status || undefined,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    isAttendanceSummary,
  )
}

export async function listDailyAttendanceReport(
  params: AttendanceDailyParams,
  signal?: AbortSignal,
): Promise<PageResponse<DailyAttendanceReportRow>> {
  validateDateFilters(params.fromDate, params.toDate)
  validateEmployeeId(params.employeeId)
  return request(
    `/attendance/daily${buildQuery({
      fromDate: params.fromDate,
      toDate: params.toDate,
      employeeId: params.employeeId,
      status: params.status || undefined,
      page: params.page,
      size: params.size,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isDailyAttendanceRow),
  )
}

export async function getMonthlyAttendanceReport(
  params: AttendanceMonthlyParams,
  signal?: AbortSignal,
): Promise<MonthlyAttendanceReport> {
  validateYearMonth(params.year, params.month)
  validateEmployeeId(params.employeeId)
  return request(
    `/attendance/monthly${buildQuery({
      year: params.year,
      month: params.month,
      employeeId: params.employeeId,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    isMonthlyAttendance,
  )
}

export async function getPayrollSummary(
  params: PayrollSummaryParams,
  signal?: AbortSignal,
): Promise<PayrollSummaryReport> {
  validateYearMonth(params.year, params.month)
  return request(
    `/payroll/summary${buildQuery({ year: params.year, month: params.month })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    isPayrollSummary,
  )
}

export async function listPayrollRecordReport(
  params: PayrollRecordsParams,
  signal?: AbortSignal,
): Promise<PageResponse<PayrollRecordReportRow>> {
  validateYearMonth(params.year, params.month)
  return request(
    `/payroll/records${buildQuery({
      year: params.year,
      month: params.month,
      page: params.page,
      size: params.size,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isPayrollRecordReportRow),
  )
}

export async function listPayrollComponentReport(
  params: PayrollSummaryParams,
  signal?: AbortSignal,
): Promise<PayrollComponentReportRow[]> {
  validateYearMonth(params.year, params.month)
  return request(
    `/payroll/components${buildQuery({ year: params.year, month: params.month })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    isArrayOf(isPayrollComponentRow),
  )
}

export function listPayrollHistoryReport(
  params: PayrollHistoryParams,
  signal?: AbortSignal,
): Promise<PageResponse<PayrollHistoryReportRow>> {
  return request(
    `/payroll/history${buildQuery({
      fromYear: params.fromYear,
      fromMonth: params.fromMonth,
      toYear: params.toYear,
      toMonth: params.toMonth,
      page: params.page,
      size: params.size,
    })}`,
    signal,
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isPayrollHistoryRow),
  )
}

export function isSupportedReportExportType(
  type: string,
): type is ReportExportType {
  return type === 'employees' || type === 'attendance' || type === 'payroll'
}

function safeFilenamePart(value: string): string {
  return value.replace(/[^A-Za-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '')
}

export function buildReportExportFilename(
  type: ReportExportType,
  params: Record<string, string | number | null | undefined>,
): string {
  const parts = ['salaryai', type, 'report']
  const year = params.year
  const month = params.month
  if (typeof year === 'number' && Number.isInteger(year)) parts.push(String(year))
  if (typeof month === 'number' && Number.isInteger(month)) {
    parts.push(String(month).padStart(2, '0'))
  }
  return `${safeFilenamePart(parts.join('-')) || 'salaryai-report'}.xlsx`
}

export async function exportReport(
  type: ReportExportType,
  params: Record<string, string | number | null | undefined>,
  signal?: AbortSignal,
): Promise<{ blob: Blob; filename: string }> {
  if (!isSupportedReportExportType(type)) {
    throw new ReportingApiError(400, INVALID_REQUEST_MESSAGE)
  }
  if (type === 'payroll' && !hasValidYearMonth(params)) {
    throw new ReportingApiError(400, 'Invalid year or month.')
  }
  if (
    (params.year !== undefined && params.year !== null) ||
    (params.month !== undefined && params.month !== null)
  ) {
    if (!hasValidYearMonth(params)) {
      throw new ReportingApiError(400, 'Invalid year or month.')
    }
  }

  let response: Response
  try {
    response = await fetch(
      `${API_BASE_URL}/exports/${type}.xlsx${buildQuery(params)}`,
      {
        method: 'GET',
        credentials: 'include',
        signal,
      },
    )
  } catch (error) {
    if (isAbortError(error)) throw error
    throw new ReportingApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, EXPORT_FAILURE_MESSAGE)
  }

  const contentType = (response.headers.get('content-type') ?? '').toLowerCase()
  if (
    !contentType.includes(
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    ) &&
    !contentType.includes('application/octet-stream')
  ) {
    throw new ReportingApiError(response.status, EXPORT_FAILURE_MESSAGE)
  }

  const blob = await response.blob()
  if (blob.size === 0) {
    throw new ReportingApiError(response.status, EXPORT_FAILURE_MESSAGE)
  }

  return { blob, filename: buildReportExportFilename(type, params) }
}

export async function downloadReportExport(
  type: ReportExportType,
  params: Record<string, string | number | null | undefined>,
): Promise<void> {
  const { blob, filename } = await exportReport(type, params)
  const url = URL.createObjectURL(blob)
  try {
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = filename
    anchor.rel = 'noopener'
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
  } finally {
    URL.revokeObjectURL(url)
  }
}
