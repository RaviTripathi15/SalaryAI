import { getCsrfToken } from './organizationApi'
import { isAbortError } from '../utils/attendanceUi'
import { apiUrl } from './apiBase'

const API_BASE_URL = apiUrl('/api/v1/organizations')

const SESSION_FAILURE_MESSAGE =
  'Your organization session is not active. Please sign in again.'
const FORBIDDEN_MESSAGE =
  'This account is not authorized for the organization workspace.'
const NOT_FOUND_MESSAGE = 'Organization profile not found.'
export const STALE_PROFILE_VERSION_MESSAGE =
  'Organization profile changed. Reload it and try again.'
const STALE_MESSAGE = STALE_PROFILE_VERSION_MESSAGE
const NETWORK_FAILURE_MESSAGE =
  'Unable to complete the request. Please try again.'
const CSRF_FAILURE_MESSAGE =
  'Unable to initialize a secure request. Please try again.'
const LOAD_FAILURE_MESSAGE =
  'Unable to load organization information. Please try again.'
const SAVE_FAILURE_MESSAGE =
  'Unable to save the organization profile. Please try again.'

const SAFE_MESSAGES = new Set([
  SESSION_FAILURE_MESSAGE,
  FORBIDDEN_MESSAGE,
  NOT_FOUND_MESSAGE,
  STALE_MESSAGE,
  NETWORK_FAILURE_MESSAGE,
  CSRF_FAILURE_MESSAGE,
  'Organization name is required.',
  'Organization email is required.',
  'Organization phone is required.',
  'Version is required.',
  'Invalid organization profile.',
  'Organization profile conflicts with an existing record.',
])

export interface OrganizationProfile {
  name: string
  email: string
  phone: string
  status: string
  version: number
}

export interface OrganizationProfileRequest {
  name: string
  email: string
  phone: string
  version: number
}

export interface OrganizationSettings {
  attendanceTimeZoneId: string | null
  attendanceCalculationPolicy: string | null
  payrollLockThrough: string | null
  organizationStatus: string
  profile: OrganizationProfile
}

export class OrganizationProfileApiError extends Error {
  readonly status: number | null

  constructor(status: number | null, message: string) {
    super(message)
    this.name = 'OrganizationProfileApiError'
    this.status = status
  }
}

export function isSafeOrganizationProfileMessage(message: string): boolean {
  return SAFE_MESSAGES.has(message.trim())
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNonBlankString(value: unknown): value is string {
  return isString(value) && value.trim().length > 0
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value) && Number.isInteger(value)
}

function isNullableString(value: unknown): value is string | null {
  return value === null || isString(value)
}

function isOrganizationProfile(value: unknown): value is OrganizationProfile {
  return (
    isRecord(value) &&
    isNonBlankString(value.name) &&
    isNonBlankString(value.email) &&
    isNonBlankString(value.phone) &&
    isNonBlankString(value.status) &&
    isInteger(value.version)
  )
}

function isOrganizationSettings(value: unknown): value is OrganizationSettings {
  return (
    isRecord(value) &&
    isNullableString(value.attendanceTimeZoneId) &&
    isNullableString(value.attendanceCalculationPolicy) &&
    isNullableString(value.payrollLockThrough) &&
    isNonBlankString(value.organizationStatus) &&
    isOrganizationProfile(value.profile)
  )
}

async function readError(
  response: Response,
  fallback: string,
): Promise<OrganizationProfileApiError> {
  let serverMessage = ''
  try {
    const body: unknown = await response.json()
    if (isRecord(body) && typeof body.error === 'string') {
      serverMessage = body.error.trim()
    }
  } catch {
    // Ignore non-JSON bodies.
  }

  if (response.status === 401) {
    return new OrganizationProfileApiError(401, SESSION_FAILURE_MESSAGE)
  }
  if (response.status === 403) {
    return new OrganizationProfileApiError(403, FORBIDDEN_MESSAGE)
  }
  if (response.status === 404) {
    return new OrganizationProfileApiError(404, NOT_FOUND_MESSAGE)
  }
  if (
    (response.status === 400 || response.status === 409) &&
    isSafeOrganizationProfileMessage(serverMessage)
  ) {
    return new OrganizationProfileApiError(response.status, serverMessage)
  }
  return new OrganizationProfileApiError(response.status, fallback)
}

async function csrfHeaders(): Promise<Record<string, string>> {
  try {
    const csrf = await getCsrfToken(CSRF_FAILURE_MESSAGE)
    return { [csrf.headerName]: csrf.token }
  } catch {
    throw new OrganizationProfileApiError(null, CSRF_FAILURE_MESSAGE)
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
    throw new OrganizationProfileApiError(null, NETWORK_FAILURE_MESSAGE)
  }

  if (!response.ok) {
    throw await readError(response, fallback)
  }

  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    throw new OrganizationProfileApiError(response.status, fallback)
  }
  if (!isResponse(payload)) {
    throw new OrganizationProfileApiError(response.status, fallback)
  }
  return payload
}

export function getOrganizationProfile(
  signal?: AbortSignal,
): Promise<OrganizationProfile> {
  return request('/profile', { method: 'GET', signal }, LOAD_FAILURE_MESSAGE, isOrganizationProfile)
}

export async function updateOrganizationProfile(
  requestBody: OrganizationProfileRequest,
): Promise<OrganizationProfile> {
  const headers = await csrfHeaders()
  return request(
    '/profile',
    {
      method: 'PUT',
      headers: {
        'Content-Type': 'application/json',
        ...headers,
      },
      body: JSON.stringify(requestBody),
    },
    SAVE_FAILURE_MESSAGE,
    isOrganizationProfile,
  )
}

export function getOrganizationSettings(
  signal?: AbortSignal,
): Promise<OrganizationSettings> {
  return request('/settings', { method: 'GET', signal }, LOAD_FAILURE_MESSAGE, isOrganizationSettings)
}
