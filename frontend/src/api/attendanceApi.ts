import { getCsrfToken } from './organizationApi'
import { apiUrl } from './apiBase'

const API_BASE_URL = apiUrl('/api/v1/organizations/attendance')

const SESSION_FAILURE_MESSAGE =
  'Your organization session is not active. Please sign in again.'
const FORBIDDEN_MESSAGE =
  'This account is not authorized for the organization workspace.'
const NOT_FOUND_MESSAGE = 'Attendance record not found.'
const STALE_MESSAGE = 'The attendance record changed. Reload it and try again.'
const INVALID_REQUEST_MESSAGE = 'Invalid request.'
const UNEXPECTED_MESSAGE = 'An unexpected error occurred.'
const CSRF_FAILURE_MESSAGE =
  'Unable to initialize a secure request. Please try again.'
const NETWORK_FAILURE_MESSAGE =
  'Unable to complete the request. Please try again.'
const LOAD_FAILURE_MESSAGE = 'Unable to load attendance information. Please try again.'
const SAVE_FAILURE_MESSAGE = 'Unable to save the attendance record. Please try again.'
const PUNCH_FAILURE_MESSAGE = 'Unable to record attendance. Please try again.'
const DECISION_FAILURE_MESSAGE = 'Unable to update the leave request. Please try again.'
const DELETE_FAILURE_MESSAGE = 'Unable to delete the attendance record. Please try again.'

const SAFE_MESSAGES = new Set([
  SESSION_FAILURE_MESSAGE,
  FORBIDDEN_MESSAGE,
  NOT_FOUND_MESSAGE,
  STALE_MESSAGE,
  INVALID_REQUEST_MESSAGE,
  UNEXPECTED_MESSAGE,
  'Invalid page index.',
  'Page size must be between 1 and 100.',
  'Invalid sort direction.',
  'Invalid sort field.',
  'Invalid year or month.',
  'Work date is required.',
  'End date must not be before start date.',
  'End time must not be before start time.',
  'Idempotency key is required.',
  'This idempotency key was used for a different attendance action.',
  'This employee already has an open check-in for the work date.',
  'There is no open check-in to match this check-out.',
  'Check-out must not occur before the matching check-in.',
  'Duplicate attendance event request.',
  'Attendance activity is not allowed for an inactive employee.',
  'A correction reason is required.',
  'Attendance for this work date is payroll locked.',
  'Corrected check-in must not be after the recorded check-out.',
  'Corrected check-out must not be before the recorded check-in.',
  'Corrected check-out must not be before corrected check-in.',
  'Name is required.',
  'A schedule with this name already exists.',
  'A schedule with employee assignments cannot be deleted.',
  'Schedule assignments for this employee must not overlap.',
  'A conflicting attendance record already exists.',
  'A leave type with this name already exists.',
  'Employee is required.',
  'Schedule is required.',
  'Leave type is required.',
  'Holiday date is required.',
  'A holiday already exists on this date.',
  'Past holidays are retained for attendance history and cannot be deleted.',
  'Leave request is required.',
  'Reason is required.',
  'Leave dates are required.',
  'This leave type is not active.',
  'An overlapping pending or approved leave request already exists.',
  'Conflicting leave request.',
  'Only pending leave requests can be decided.',
  'Only pending leave requests can be cancelled.',
  'Attendance settings are not configured for this organization.',
  'Organization timezone is required.',
  'Invalid IANA timezone identifier.',
  'Working days are required.',
  'Invalid working day.',
  'Start time and end time are required.',
  'End time must be after start time unless the schedule is overnight.',
  'Break duration must not be negative.',
  'must not be null',
  'must not be blank',
  'size must be between 0 and 64',
  'size must be between 0 and 100',
  'size must be between 0 and 150',
  'size must be between 0 and 500',
  'must be greater than or equal to 0',
  'must be less than or equal to 240',
  'must be less than or equal to 480',
])

export type AttendanceStatus =
  | 'PRESENT'
  | 'ABSENT'
  | 'LATE'
  | 'HALF_DAY'
  | 'INCOMPLETE'
  | 'ON_LEAVE'
  | 'HOLIDAY'
  | 'WEEK_OFF'

export type AttendanceEventType = 'CHECK_IN' | 'CHECK_OUT'
export type LeaveStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'
export type CalculationPolicy = 'STANDARD' | 'FLEXIBLE' | 'STRICT'
export type SortDirection = 'asc' | 'desc'

export type AttendanceSortField =
  | 'workDate'
  | 'status'
  | 'employee.employeeCode'
  | 'employee.firstName'
  | 'employee.lastName'
  | 'firstCheckIn'
  | 'lastCheckOut'
  | 'workedMinutes'
  | 'createdAt'
  | 'updatedAt'

export const ATTENDANCE_STATUSES: AttendanceStatus[] = [
  'PRESENT',
  'ABSENT',
  'LATE',
  'HALF_DAY',
  'INCOMPLETE',
  'ON_LEAVE',
  'HOLIDAY',
  'WEEK_OFF',
]

export const LEAVE_STATUSES: LeaveStatus[] = [
  'PENDING',
  'APPROVED',
  'REJECTED',
  'CANCELLED',
]

export const WORKING_DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN']

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  first: boolean
  last: boolean
}

export interface DailyAttendanceResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  workDate: string
  status: AttendanceStatus
  scheduledStart: string | null
  scheduledEnd: string | null
  firstCheckIn: string | null
  lastCheckOut: string | null
  workedMinutes: number
  lateMinutes: number
  breakMinutes: number
  version: number
}

export interface PunchResponse {
  eventId: number
  dailyAttendanceId: number | null
  eventType: AttendanceEventType
  employeeId: number
  workDate: string
  occurredAt: string
  timeZoneId: string
  duplicateRequest: boolean
  dailyAttendance: DailyAttendanceResponse | null
}

export interface AttendanceEventResponse {
  id: number
  employeeId: number
  eventType: AttendanceEventType
  occurredAt: string
  workDate: string
  timeZoneId: string
  createdAt: string
}

export interface StatusCountResponse {
  status: AttendanceStatus
  total: number
}

export interface MonthlySummaryResponse {
  year: number
  month: number
  employeeId: number | null
  totalDays: number
  statusCounts: Partial<Record<AttendanceStatus, number>>
  presentDays: number
  lateDays: number
  incompleteDays: number
}

export interface AuditRecordResponse {
  id: number
  entityType: string
  entityId: number
  action: string
  actor: string
  detail: string
  occurredAt: string
}

export interface CorrectionResponse {
  id: number
  dailyAttendanceId: number
  employeeId: number
  reason: string
  previousStatus: AttendanceStatus
  correctedStatus: AttendanceStatus
  previousCheckIn: string | null
  previousCheckOut: string | null
  correctedCheckIn: string | null
  correctedCheckOut: string | null
  expectedVersion: number
  actor: string
  correctedAt: string
  payrollLocked: boolean
}

export interface AttendanceSettingsResponse {
  id: number
  timeZoneId: string
  gracePeriodMinutes: number
  calculationPolicy: CalculationPolicy
  defaultStartTime: string
  defaultEndTime: string
  defaultBreakMinutes: number
  defaultWorkingDays: string
  payrollLockThrough: string | null
  version: number
}

export interface ScheduleResponse {
  id: number
  name: string
  startTime: string
  endTime: string
  breakMinutes: number
  workingDays: string
  effectiveFrom: string
  effectiveTo: string | null
  active: boolean
  overnight: boolean
  version: number
}

export interface ScheduleAssignmentResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  scheduleId: number
  scheduleName: string
  effectiveFrom: string
  effectiveTo: string | null
  version: number
}

export interface LeaveTypeResponse {
  id: number
  name: string
  paid: boolean
  active: boolean
  version: number
}

export interface HolidayResponse {
  id: number
  name: string
  holidayDate: string
  description: string | null
  calendarName: string | null
  version: number
}

export interface LeaveRequestResponse {
  id: number
  employeeId: number
  employeeCode: string
  employeeName: string
  leaveTypeId: number
  leaveTypeName: string
  paid: boolean
  startDate: string
  endDate: string
  reason: string
  status: LeaveStatus
  decidedBy: string | null
  decidedAt: string | null
  version: number
}

export interface PunchRequest {
  employeeId: number
  idempotencyKey: string
  occurredAt?: string | null
}

export interface CorrectionRequest {
  dailyAttendanceId: number
  reason: string
  correctedStatus: AttendanceStatus
  correctedCheckIn?: string | null
  correctedCheckOut?: string | null
  expectedVersion: number
}

export interface AttendanceSettingsRequest {
  timeZoneId: string
  gracePeriodMinutes: number
  calculationPolicy: CalculationPolicy
  defaultStartTime: string
  defaultEndTime: string
  defaultBreakMinutes: number
  defaultWorkingDays: string
  payrollLockThrough?: string | null
  version: number
}

export interface ScheduleRequest {
  name: string
  startTime: string
  endTime: string
  breakMinutes: number
  workingDays: string
  effectiveFrom: string
  effectiveTo?: string | null
  active: boolean
  overnight: boolean
  version?: number | null
}

export interface ScheduleAssignmentRequest {
  employeeId: number
  scheduleId: number
  effectiveFrom: string
  effectiveTo?: string | null
  version?: number | null
}

export interface LeaveTypeRequest {
  name: string
  paid: boolean
  active: boolean
  version?: number | null
}

export interface HolidayRequest {
  name: string
  holidayDate: string
  description?: string | null
  calendarName?: string | null
  version?: number | null
}

export interface LeaveRequestCreate {
  employeeId: number
  leaveTypeId: number
  startDate: string
  endDate: string
  reason: string
}

export interface DailyAttendanceParams {
  page: number
  size: number
  sortBy?: AttendanceSortField
  sortDirection?: SortDirection
  employeeId?: number | null
  fromDate?: string | null
  toDate?: string | null
  status?: AttendanceStatus | null
}

export interface DailyOverviewParams {
  date: string
  page: number
  size: number
}

export interface EventParams {
  page: number
  size: number
  employeeId?: number | null
  fromDate?: string | null
  toDate?: string | null
}

export interface MonthlyParams {
  year: number
  month: number
  employeeId?: number | null
}

export interface AuditParams {
  page: number
  size: number
  entityType?: string | null
  entityId?: number | null
  fromTime?: string | null
  toTime?: string | null
}

export interface CorrectionParams {
  page: number
  size: number
  dailyAttendanceId?: number | null
}

export interface HolidayParams {
  page: number
  size: number
  fromDate?: string | null
  toDate?: string | null
}

export interface LeaveRequestParams {
  page: number
  size: number
  employeeId?: number | null
  status?: LeaveStatus | null
  fromDate?: string | null
  toDate?: string | null
}

// Carries only a safe message and the status needed by the pages.
export class AttendanceApiError extends Error {
  readonly status: number | null

  constructor(status: number | null, message: string) {
    super(message)
    this.name = 'AttendanceApiError'
    this.status = status
  }
}

export function isSafeAttendanceMessage(message: string): boolean {
  return SAFE_MESSAGES.has(message.trim())
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

function isBoolean(value: unknown): value is boolean {
  return typeof value === 'boolean'
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNullableString(value: unknown): value is string | null {
  return value === null || typeof value === 'string'
}

function isDateString(value: unknown): value is string {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
}

function isNullableDateString(value: unknown): value is string | null {
  return value === null || isDateString(value)
}

function isTimeString(value: unknown): value is string {
  return typeof value === 'string' && /^\d{2}:\d{2}/.test(value)
}

function isInstantString(value: unknown): value is string {
  return typeof value === 'string' && !Number.isNaN(Date.parse(value))
}

function isNullableInstant(value: unknown): value is string | null {
  return value === null || isInstantString(value)
}

function isAttendanceStatus(value: unknown): value is AttendanceStatus {
  return ATTENDANCE_STATUSES.includes(value as AttendanceStatus)
}

function isEventType(value: unknown): value is AttendanceEventType {
  return value === 'CHECK_IN' || value === 'CHECK_OUT'
}

function isLeaveStatus(value: unknown): value is LeaveStatus {
  return LEAVE_STATUSES.includes(value as LeaveStatus)
}

function isCalculationPolicy(value: unknown): value is CalculationPolicy {
  return value === 'STANDARD' || value === 'FLEXIBLE' || value === 'STRICT'
}

function isDailyAttendance(value: unknown): value is DailyAttendanceResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isNumber(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isDateString(value.workDate) &&
    isAttendanceStatus(value.status) &&
    isNullableInstant(value.scheduledStart) &&
    isNullableInstant(value.scheduledEnd) &&
    isNullableInstant(value.firstCheckIn) &&
    isNullableInstant(value.lastCheckOut) &&
    isNumber(value.workedMinutes) &&
    isNumber(value.lateMinutes) &&
    isNumber(value.breakMinutes) &&
    isNumber(value.version)
  )
}

function isPunchResponse(value: unknown): value is PunchResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.eventId) &&
    (value.dailyAttendanceId === null || isNumber(value.dailyAttendanceId)) &&
    isEventType(value.eventType) &&
    isNumber(value.employeeId) &&
    isDateString(value.workDate) &&
    isInstantString(value.occurredAt) &&
    isString(value.timeZoneId) &&
    isBoolean(value.duplicateRequest) &&
    (value.dailyAttendance === null || isDailyAttendance(value.dailyAttendance))
  )
}

function isAttendanceEvent(value: unknown): value is AttendanceEventResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isNumber(value.employeeId) &&
    isEventType(value.eventType) &&
    isInstantString(value.occurredAt) &&
    isDateString(value.workDate) &&
    isString(value.timeZoneId) &&
    isInstantString(value.createdAt)
  )
}

function isStatusCount(value: unknown): value is StatusCountResponse {
  return isRecord(value) && isAttendanceStatus(value.status) && isNumber(value.total)
}

function isMonthlySummary(value: unknown): value is MonthlySummaryResponse {
  if (!isRecord(value) || !isRecord(value.statusCounts)) return false

  return (
    isNumber(value.year) &&
    isNumber(value.month) &&
    (value.employeeId === null || isNumber(value.employeeId)) &&
    isNumber(value.totalDays) &&
    isNumber(value.presentDays) &&
    isNumber(value.lateDays) &&
    isNumber(value.incompleteDays)
  )
}

function isAuditRecord(value: unknown): value is AuditRecordResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isString(value.entityType) &&
    isNumber(value.entityId) &&
    isString(value.action) &&
    isString(value.actor) &&
    isString(value.detail) &&
    isInstantString(value.occurredAt)
  )
}

function isCorrection(value: unknown): value is CorrectionResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isNumber(value.dailyAttendanceId) &&
    isNumber(value.employeeId) &&
    isString(value.reason) &&
    isAttendanceStatus(value.previousStatus) &&
    isAttendanceStatus(value.correctedStatus) &&
    isNullableInstant(value.previousCheckIn) &&
    isNullableInstant(value.previousCheckOut) &&
    isNullableInstant(value.correctedCheckIn) &&
    isNullableInstant(value.correctedCheckOut) &&
    isNumber(value.expectedVersion) &&
    isString(value.actor) &&
    isInstantString(value.correctedAt) &&
    isBoolean(value.payrollLocked)
  )
}

function isSettings(value: unknown): value is AttendanceSettingsResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isString(value.timeZoneId) &&
    isNumber(value.gracePeriodMinutes) &&
    isCalculationPolicy(value.calculationPolicy) &&
    isTimeString(value.defaultStartTime) &&
    isTimeString(value.defaultEndTime) &&
    isNumber(value.defaultBreakMinutes) &&
    isString(value.defaultWorkingDays) &&
    isNullableDateString(value.payrollLockThrough) &&
    isNumber(value.version)
  )
}

function isSchedule(value: unknown): value is ScheduleResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isString(value.name) &&
    isTimeString(value.startTime) &&
    isTimeString(value.endTime) &&
    isNumber(value.breakMinutes) &&
    isString(value.workingDays) &&
    isDateString(value.effectiveFrom) &&
    isNullableDateString(value.effectiveTo) &&
    isBoolean(value.active) &&
    isBoolean(value.overnight) &&
    isNumber(value.version)
  )
}

function isAssignment(value: unknown): value is ScheduleAssignmentResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isNumber(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isNumber(value.scheduleId) &&
    isString(value.scheduleName) &&
    isDateString(value.effectiveFrom) &&
    isNullableDateString(value.effectiveTo) &&
    isNumber(value.version)
  )
}

function isLeaveType(value: unknown): value is LeaveTypeResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isString(value.name) &&
    isBoolean(value.paid) &&
    isBoolean(value.active) &&
    isNumber(value.version)
  )
}

function isHoliday(value: unknown): value is HolidayResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isString(value.name) &&
    isDateString(value.holidayDate) &&
    isNullableString(value.description) &&
    isNullableString(value.calendarName) &&
    isNumber(value.version)
  )
}

function isLeaveRequest(value: unknown): value is LeaveRequestResponse {
  if (!isRecord(value)) return false

  return (
    isNumber(value.id) &&
    isNumber(value.employeeId) &&
    isString(value.employeeCode) &&
    isString(value.employeeName) &&
    isNumber(value.leaveTypeId) &&
    isString(value.leaveTypeName) &&
    isBoolean(value.paid) &&
    isDateString(value.startDate) &&
    isDateString(value.endDate) &&
    isString(value.reason) &&
    isLeaveStatus(value.status) &&
    isNullableString(value.decidedBy) &&
    isNullableInstant(value.decidedAt) &&
    isNumber(value.version)
  )
}

function isPage<T>(value: unknown, isItem: (item: unknown) => item is T): value is PageResponse<T> {
  if (!isRecord(value) || !Array.isArray(value.content)) return false

  return (
    value.content.every(isItem) &&
    isNumber(value.page) &&
    isNumber(value.size) &&
    isNumber(value.totalElements) &&
    isNumber(value.totalPages) &&
    isBoolean(value.first) &&
    isBoolean(value.last)
  )
}

function isArrayOf<T>(isItem: (item: unknown) => item is T) {
  return (value: unknown): value is T[] =>
    Array.isArray(value) && value.every(isItem)
}

function isAbortError(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'name' in error &&
    error.name === 'AbortError'
  )
}

async function readError(response: Response, fallback: string): Promise<AttendanceApiError> {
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
    return new AttendanceApiError(401, SESSION_FAILURE_MESSAGE)
  }

  if (response.status === 403) {
    return new AttendanceApiError(403, FORBIDDEN_MESSAGE)
  }

  if (response.status === 404) {
    return new AttendanceApiError(404, NOT_FOUND_MESSAGE)
  }

  if (
    (response.status === 400 || response.status === 409) &&
    SAFE_MESSAGES.has(serverMessage)
  ) {
    return new AttendanceApiError(response.status, serverMessage)
  }

  return new AttendanceApiError(response.status, fallback)
}

async function csrfHeaders(): Promise<Record<string, string>> {
  try {
    const csrf = await getCsrfToken(CSRF_FAILURE_MESSAGE)
    return { [csrf.headerName]: csrf.token }
  } catch {
    throw new AttendanceApiError(null, CSRF_FAILURE_MESSAGE)
  }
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
    throw new AttendanceApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, fallback)
  }

  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    throw new AttendanceApiError(response.status, fallback)
  }

  if (!isResponse(payload)) {
    throw new AttendanceApiError(response.status, fallback)
  }

  return payload
}

async function requestEmpty(
  path: string,
  init: RequestInit,
  fallback: string,
): Promise<void> {
  let response: Response

  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      credentials: 'include',
      ...init,
    })
  } catch (error) {
    if (isAbortError(error)) throw error
    throw new AttendanceApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, fallback)
  }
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

async function remove(path: string, fallback: string): Promise<void> {
  const headers = await csrfHeaders()
  return requestEmpty(path, { method: 'DELETE', headers }, fallback)
}

function listInit(signal?: AbortSignal): RequestInit {
  const init: RequestInit = { method: 'GET' }
  if (signal) init.signal = signal
  return init
}

function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue
    const text = String(value).trim()
    if (text.length > 0) search.set(key, text)
  }
  const encoded = search.toString()
  return encoded.length > 0 ? `?${encoded}` : ''
}

export function checkIn(request: PunchRequest): Promise<PunchResponse> {
  return mutate('/punches/check-in', 'POST', request, PUNCH_FAILURE_MESSAGE, isPunchResponse)
}

export function checkOut(request: PunchRequest): Promise<PunchResponse> {
  return mutate('/punches/check-out', 'POST', request, PUNCH_FAILURE_MESSAGE, isPunchResponse)
}

export function listEvents(params: EventParams, signal?: AbortSignal): Promise<PageResponse<AttendanceEventResponse>> {
  return request(
    `/events${query({
      employeeId: params.employeeId,
      fromDate: params.fromDate,
      toDate: params.toDate,
      page: params.page,
      size: params.size,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isAttendanceEvent),
  )
}

export function listDailyAttendance(
  params: DailyAttendanceParams,
  signal?: AbortSignal,
): Promise<PageResponse<DailyAttendanceResponse>> {
  return request(
    `/daily${query({
      employeeId: params.employeeId,
      fromDate: params.fromDate,
      toDate: params.toDate,
      status: params.status,
      page: params.page,
      size: params.size,
      sortBy: params.sortBy ?? 'workDate',
      sortDirection: params.sortDirection ?? 'asc',
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isDailyAttendance),
  )
}

export function getDailyOverview(
  params: DailyOverviewParams,
  signal?: AbortSignal,
): Promise<PageResponse<DailyAttendanceResponse>> {
  return request(
    `/daily/overview${query({ date: params.date, page: params.page, size: params.size })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isDailyAttendance),
  )
}

export function getDailyStatusCounts(
  date: string,
  signal?: AbortSignal,
): Promise<StatusCountResponse[]> {
  return request(
    `/daily/status-counts${query({ date })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    isArrayOf(isStatusCount),
  )
}

export function getDailyRecord(
  employeeId: number,
  date: string,
  signal?: AbortSignal,
): Promise<DailyAttendanceResponse> {
  return request(
    `/daily/${encodeURIComponent(employeeId)}/${encodeURIComponent(date)}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    isDailyAttendance,
  )
}

export function getMonthlySummary(
  params: MonthlyParams,
  signal?: AbortSignal,
): Promise<MonthlySummaryResponse> {
  return request(
    `/monthly${query({
      year: params.year,
      month: params.month,
      employeeId: params.employeeId,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    isMonthlySummary,
  )
}

export function listAuditRecords(
  params: AuditParams,
  signal?: AbortSignal,
): Promise<PageResponse<AuditRecordResponse>> {
  return request(
    `/audit${query({
      entityType: params.entityType,
      entityId: params.entityId,
      fromTime: params.fromTime,
      toTime: params.toTime,
      page: params.page,
      size: params.size,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isAuditRecord),
  )
}

export function listCorrections(
  params: CorrectionParams,
  signal?: AbortSignal,
): Promise<PageResponse<CorrectionResponse>> {
  return request(
    `/corrections${query({
      dailyAttendanceId: params.dailyAttendanceId,
      page: params.page,
      size: params.size,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isCorrection),
  )
}

export function createCorrection(requestBody: CorrectionRequest): Promise<CorrectionResponse> {
  return mutate(
    '/corrections',
    'POST',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isCorrection,
  )
}

export function getAttendanceSettings(signal?: AbortSignal): Promise<AttendanceSettingsResponse> {
  return request('/settings', listInit(signal), LOAD_FAILURE_MESSAGE, isSettings)
}

export function updateAttendanceSettings(
  requestBody: AttendanceSettingsRequest,
): Promise<AttendanceSettingsResponse> {
  return mutate('/settings', 'PUT', requestBody, SAVE_FAILURE_MESSAGE, isSettings)
}

export function listSchedules(signal?: AbortSignal): Promise<ScheduleResponse[]> {
  return request('/schedules', listInit(signal), LOAD_FAILURE_MESSAGE, isArrayOf(isSchedule))
}

export function createSchedule(requestBody: ScheduleRequest): Promise<ScheduleResponse> {
  return mutate('/schedules', 'POST', requestBody, SAVE_FAILURE_MESSAGE, isSchedule)
}

export function updateSchedule(id: number, requestBody: ScheduleRequest): Promise<ScheduleResponse> {
  return mutate(`/schedules/${encodeURIComponent(id)}`, 'PUT', requestBody, SAVE_FAILURE_MESSAGE, isSchedule)
}

export function deleteSchedule(id: number, version: number): Promise<void> {
  return remove(
    `/schedules/${encodeURIComponent(id)}${query({ version })}`,
    DELETE_FAILURE_MESSAGE,
  )
}

export function listAssignments(
  employeeId: number | null,
  signal?: AbortSignal,
): Promise<ScheduleAssignmentResponse[]> {
  return request(
    `/assignments${query({ employeeId })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    isArrayOf(isAssignment),
  )
}

export function createAssignment(
  requestBody: ScheduleAssignmentRequest,
): Promise<ScheduleAssignmentResponse> {
  return mutate('/assignments', 'POST', requestBody, SAVE_FAILURE_MESSAGE, isAssignment)
}

export function updateAssignment(
  id: number,
  requestBody: ScheduleAssignmentRequest,
): Promise<ScheduleAssignmentResponse> {
  return mutate(
    `/assignments/${encodeURIComponent(id)}`,
    'PUT',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isAssignment,
  )
}

export function deleteAssignment(id: number, version: number): Promise<void> {
  return remove(
    `/assignments/${encodeURIComponent(id)}${query({ version })}`,
    DELETE_FAILURE_MESSAGE,
  )
}

export function listLeaveTypes(signal?: AbortSignal): Promise<LeaveTypeResponse[]> {
  return request('/leave-types', listInit(signal), LOAD_FAILURE_MESSAGE, isArrayOf(isLeaveType))
}

export function createLeaveType(requestBody: LeaveTypeRequest): Promise<LeaveTypeResponse> {
  return mutate('/leave-types', 'POST', requestBody, SAVE_FAILURE_MESSAGE, isLeaveType)
}

export function updateLeaveType(
  id: number,
  requestBody: LeaveTypeRequest,
): Promise<LeaveTypeResponse> {
  return mutate(
    `/leave-types/${encodeURIComponent(id)}`,
    'PUT',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isLeaveType,
  )
}

export function listHolidays(
  params: HolidayParams,
  signal?: AbortSignal,
): Promise<PageResponse<HolidayResponse>> {
  return request(
    `/holidays${query({
      fromDate: params.fromDate,
      toDate: params.toDate,
      page: params.page,
      size: params.size,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isHoliday),
  )
}

export function createHoliday(requestBody: HolidayRequest): Promise<HolidayResponse> {
  return mutate('/holidays', 'POST', requestBody, SAVE_FAILURE_MESSAGE, isHoliday)
}

export function updateHoliday(id: number, requestBody: HolidayRequest): Promise<HolidayResponse> {
  return mutate(
    `/holidays/${encodeURIComponent(id)}`,
    'PUT',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isHoliday,
  )
}

export function deleteHoliday(id: number, version: number): Promise<void> {
  return remove(
    `/holidays/${encodeURIComponent(id)}${query({ version })}`,
    DELETE_FAILURE_MESSAGE,
  )
}

export function listLeaveRequests(
  params: LeaveRequestParams,
  signal?: AbortSignal,
): Promise<PageResponse<LeaveRequestResponse>> {
  return request(
    `/leave-requests${query({
      employeeId: params.employeeId,
      status: params.status,
      fromDate: params.fromDate,
      toDate: params.toDate,
      page: params.page,
      size: params.size,
    })}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    (value) => isPage(value, isLeaveRequest),
  )
}

export function getLeaveRequest(
  id: number,
  signal?: AbortSignal,
): Promise<LeaveRequestResponse> {
  return request(
    `/leave-requests/${encodeURIComponent(id)}`,
    listInit(signal),
    LOAD_FAILURE_MESSAGE,
    isLeaveRequest,
  )
}

export function createLeaveRequest(
  requestBody: LeaveRequestCreate,
): Promise<LeaveRequestResponse> {
  return mutate(
    '/leave-requests',
    'POST',
    requestBody,
    SAVE_FAILURE_MESSAGE,
    isLeaveRequest,
  )
}

function decideLeave(
  id: number,
  action: 'approve' | 'reject' | 'cancel',
  version: number,
): Promise<LeaveRequestResponse> {
  return mutate(
    `/leave-requests/${encodeURIComponent(id)}/${action}`,
    'POST',
    { version },
    DECISION_FAILURE_MESSAGE,
    isLeaveRequest,
  )
}

export function approveLeaveRequest(id: number, version: number): Promise<LeaveRequestResponse> {
  return decideLeave(id, 'approve', version)
}

export function rejectLeaveRequest(id: number, version: number): Promise<LeaveRequestResponse> {
  return decideLeave(id, 'reject', version)
}

export function cancelLeaveRequest(id: number, version: number): Promise<LeaveRequestResponse> {
  return decideLeave(id, 'cancel', version)
}
