import {
  PayrollApiError,
  isSafePayrollMessage,
} from '../api/payrollApi'
import {
  getCurrentOrganization,
  OrganizationApiError,
} from '../api/organizationApi'
import { hasStatus } from './attendanceUi'

const FORBIDDEN_MESSAGE =
  'This account is not authorized for the organization workspace.'

export function isSessionExpired(error: unknown): boolean {
  return hasStatus(error, 401)
}

export async function reverifyPayrollSession(
  error: unknown,
  onInvalid: () => void,
): Promise<boolean> {
  if (!hasStatus(error, 403)) return false

  try {
    await getCurrentOrganization()
    return false
  } catch (sessionError) {
    if (
      sessionError instanceof OrganizationApiError &&
      (sessionError.status === 401 || sessionError.status === 403)
    ) {
      onInvalid()
      return true
    }

    return false
  }
}

export function forbiddenMessage(): string {
  return FORBIDDEN_MESSAGE
}

export async function payrollMutationMessage(
  error: unknown,
  fallback: string,
  onInvalid: () => void,
): Promise<string | null> {
  if (isSessionExpired(error)) {
    onInvalid()
    return null
  }

  if (hasStatus(error, 403)) {
    const invalid = await reverifyPayrollSession(error, onInvalid)
    return invalid ? null : forbiddenMessage()
  }

  if (error instanceof PayrollApiError && isSafePayrollMessage(error.message)) {
    return error.message
  }

  return fallback
}
