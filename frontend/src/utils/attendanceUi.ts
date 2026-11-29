export function isAbortError(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'name' in error &&
    error.name === 'AbortError'
  )
}

export function attendanceErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message.trim().length > 0) {
    return error.message
  }

  return fallback
}

export function hasStatus(error: unknown, status: number): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'status' in error &&
    error.status === status
  )
}

export function todayIsoDate(): string {
  const now = new Date()
  const year = now.getFullYear()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

export function monthKey(date: string): string {
  return date.slice(0, 7)
}

export function shiftMonth(month: string, delta: number): string {
  const [yearText, monthText] = month.split('-')
  const year = Number(yearText)
  const monthIndex = Number(monthText) - 1
  if (!Number.isInteger(year) || !Number.isInteger(monthIndex)) return month

  const shifted = new Date(Date.UTC(year, monthIndex + delta, 1))
  return shifted.toISOString().slice(0, 7)
}

export function monthLabel(month: string): string {
  const [yearText, monthText] = month.split('-')
  const year = Number(yearText)
  const monthIndex = Number(monthText) - 1
  if (!Number.isInteger(year) || !Number.isInteger(monthIndex)) return month

  return new Intl.DateTimeFormat('en-US', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(year, monthIndex, 1)))
}

export function formatDate(value: string | null | undefined): string {
  if (!value) return '—'
  const date = value.slice(0, 10)
  return /^\d{4}-\d{2}-\d{2}$/.test(date) ? date : value
}

export function formatInstant(value: string | null | undefined): string {
  if (!value) return '—'
  const parsed = new Date(value)
  if (Number.isNaN(parsed.getTime())) return value

  return new Intl.DateTimeFormat('en-GB', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone: 'UTC',
  }).format(parsed)
}

const padTimePart = (value: number): string => String(value).padStart(2, '0')

/** Renders an instant as a wall-clock value in UTC for datetime-local inputs. */
export function toUtcDateTimeLocal(value: string | null | undefined): string {
  if (!value) return ''
  const parsed = new Date(value)
  if (Number.isNaN(parsed.getTime())) return ''
  return `${parsed.getUTCFullYear()}-${padTimePart(parsed.getUTCMonth() + 1)}-${padTimePart(parsed.getUTCDate())}T${padTimePart(parsed.getUTCHours())}:${padTimePart(parsed.getUTCMinutes())}`
}

/** Parses a datetime-local wall-clock value as UTC, never as browser-local time. */
export function parseUtcDateTimeLocal(value: string): string | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/.exec(value)
  if (!match) return null

  const [year, month, day, hour, minute] = match.slice(1).map(Number)
  const parsed = new Date(Date.UTC(year, month - 1, day, hour, minute))
  if (
    Number.isNaN(parsed.getTime()) ||
    parsed.getUTCFullYear() !== year ||
    parsed.getUTCMonth() + 1 !== month ||
    parsed.getUTCDate() !== day ||
    parsed.getUTCHours() !== hour ||
    parsed.getUTCMinutes() !== minute
  ) {
    return null
  }
  return parsed.toISOString()
}

export function formatClock(value: string | null | undefined): string {
  if (!value) return '—'
  if (/^\d{2}:\d{2}/.test(value)) return value.slice(0, 5)

  return formatInstant(value)
}

export function formatMinutes(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—'
  const hours = Math.floor(value / 60)
  const minutes = value % 60
  if (hours === 0) return `${minutes}m`
  if (minutes === 0) return `${hours}h`
  return `${hours}h ${minutes}m`
}

export function statusBadgeClass(status: string): string {
  const normalized = status.toLowerCase()
  if (normalized === 'present' || normalized === 'approved' || normalized === 'active') {
    return 'employee-badge employee-badge-active'
  }
  if (
    normalized === 'late' ||
    normalized === 'incomplete' ||
    normalized === 'pending' ||
    normalized === 'inactive'
  ) {
    return 'employee-badge employee-badge-inactive'
  }
  if (normalized === 'absent' || normalized === 'rejected' || normalized === 'cancelled') {
    return 'employee-badge employee-badge-absent'
  }
  return 'employee-badge'
}

export function pageSummary(
  page: number,
  size: number,
  totalElements: number,
  label: string,
): string {
  if (totalElements === 0) return `No ${label} found`
  const start = page * size + 1
  const end = Math.min((page + 1) * size, totalElements)
  return `Showing ${start}–${end} of ${totalElements} ${label}`
}
