
import { apiUrl } from './apiBase'

const API_BASE_URL = apiUrl('/api/v1/platform-admin')
const CSRF_URL = apiUrl('/api/v1/csrf')

const INVALID_LOGIN_MESSAGE = 'Invalid email or password.'
const THROTTLE_MESSAGE = 'Too many sign-in attempts. Try again later.'
const LIMITER_UNAVAILABLE_MESSAGE =
  'Sign-in is temporarily unavailable. Please try again later.'
const SESSION_FAILURE_MESSAGE =
  'Your administrator session is not active. Please sign in again.'
const WRONG_PRINCIPAL_MESSAGE =
  'This account is not authorized for platform administration.'
const NOT_FOUND_MESSAGE = 'The requested item was not found.'
const GENERIC_FAILURE_MESSAGE =
  'Unable to complete the request. Please try again.'

// Only messages explicitly emitted by the platform-admin API are safe to
// surface. Raw response bodies may contain internal framework or database
// details and must never be shown to users.
const SAFE_SERVER_MESSAGES = new Set([
  INVALID_LOGIN_MESSAGE,
  THROTTLE_MESSAGE,
  LIMITER_UNAVAILABLE_MESSAGE,
])

// Information returned after a successful administrator login.
export interface AdminLoginResponse {
  id: number
  email: string
  role: string
}

// Organization information returned by the review API.
export interface OrganizationReview {
  id: number
  name: string
  email: string
  phone: string
  status: string
  createdAt: string
}

export type OrganizationStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export type OrganizationStatusCounts = Record<OrganizationStatus, number>

interface CsrfResponse {
  headerName: string
  token: string
}

// Obtain a CSRF token before sending a protected request.
async function getCsrfToken(): Promise<CsrfResponse> {
  const response = await fetch(CSRF_URL, {
    method: 'GET',
    credentials: 'include',
  })

  if (!response.ok) {
    throw new Error('Unable to initialize secure request. Please try again.')
  }

  return response.json() as Promise<CsrfResponse>
}

// Read only an explicitly safe server message; otherwise map the status to a
// user-safe message. The raw response body is never returned to the UI.
async function readError(
  response: Response,
  loginFallback = INVALID_LOGIN_MESSAGE,
): Promise<string> {
  let serverMessage = ''

  try {
    const parsed = JSON.parse(await response.text()) as {
      error?: unknown
      message?: unknown
    }

    for (const candidate of [parsed.error, parsed.message]) {
      if (typeof candidate === 'string' && candidate.trim()) {
        serverMessage = candidate.trim()
        break
      }
    }
  } catch {
    // Malformed or non-JSON bodies deliberately use the generic message.
  }

  if (SAFE_SERVER_MESSAGES.has(serverMessage)) {
    return serverMessage
  }

  switch (response.status) {
    case 401:
      return loginFallback
    case 403:
      return WRONG_PRINCIPAL_MESSAGE
    case 404:
      return NOT_FOUND_MESSAGE
    case 429:
      return THROTTLE_MESSAGE
    case 503:
      return LIMITER_UNAVAILABLE_MESSAGE
    default:
      return GENERIC_FAILURE_MESSAGE
  }
}

// Sign in the platform administrator.
export async function loginPlatformAdmin(
  email: string,
  password: string,
): Promise<AdminLoginResponse> {
  const csrf = await getCsrfToken()

  const response = await fetch(`${API_BASE_URL}/login`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      [csrf.headerName]: csrf.token,
    },
    body: JSON.stringify({ email, password }),
  })

  if (!response.ok) {
    throw new Error(await readError(response, INVALID_LOGIN_MESSAGE))
  }

  return response.json() as Promise<AdminLoginResponse>
}

// Verify the currently signed-in administrator's session.
export async function getCurrentPlatformAdmin(): Promise<AdminLoginResponse> {
  const response = await fetch(`${API_BASE_URL}/me`, {
    method: 'GET',
    credentials: 'include',
  })

  if (!response.ok) {
    throw new Error(SESSION_FAILURE_MESSAGE)
  }

  return response.json() as Promise<AdminLoginResponse>
}

// Sign out the platform administrator.
export async function logoutPlatformAdmin(): Promise<void> {
  const csrf = await getCsrfToken()

  const response = await fetch(`${API_BASE_URL}/logout`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      [csrf.headerName]: csrf.token,
    },
  })

  if (!response.ok) {
    throw new Error(await readError(response, SESSION_FAILURE_MESSAGE))
  }
}

// Retrieve organizations waiting for platform-admin review.
export async function getPendingOrganizations(): Promise<OrganizationReview[]> {
  const response = await fetch(`${API_BASE_URL}/organizations/pending`, {
    method: 'GET',
    credentials: 'include',
  })

  if (!response.ok) {
    throw new Error(await readError(response, SESSION_FAILURE_MESSAGE))
  }

  return response.json() as Promise<OrganizationReview[]>
}

// Approve or reject a pending organization.
export async function reviewOrganization(
  id: number,
  action: 'approve' | 'reject',
): Promise<OrganizationReview> {
  const csrf = await getCsrfToken()

  const response = await fetch(
    `${API_BASE_URL}/organizations/${id}/${action}`,
    {
      method: 'PATCH',
      credentials: 'include',
      headers: {
        [csrf.headerName]: csrf.token,
      },
    },
  )  

  if (!response.ok) {
    throw new Error(await readError(response, SESSION_FAILURE_MESSAGE))
  }

  return response.json() as Promise<OrganizationReview>
}


// Retrieve live organization counts grouped by status.
export async function getOrganizationStatusCounts(): Promise<OrganizationStatusCounts> {
  const response = await fetch(`${API_BASE_URL}/organizations/counts`, {
    method: 'GET',
    credentials: 'include',
  })

  if (!response.ok) {
    throw new Error(await readError(response, SESSION_FAILURE_MESSAGE))
  }

  return response.json() as Promise<OrganizationStatusCounts>
}




export async function getOrganizationsByStatus(
  status: OrganizationStatus,
): Promise<OrganizationReview[]> {
  const response = await fetch(
    `${API_BASE_URL}/organizations?status=${status}`,
    {
      method: 'GET',
      credentials: 'include',
    },
  )

  if (!response.ok) {
    throw new Error(await readError(response, SESSION_FAILURE_MESSAGE))
  }

  return response.json() as Promise<OrganizationReview[]>
}
