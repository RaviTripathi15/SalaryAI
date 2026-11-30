import type { Decimal } from '../api/payrollApi'

const WARNING_LABELS: Record<string, string> = {
  NON_POSITIVE_BASIC_SALARY: 'Basic salary is not positive.',
  PAYABLE_UNITS_EXCEED_DIVISOR: 'Payable units exceed the configured divisor.',
  NEGATIVE_NET_PAYABLE: 'Net payable is negative.',
  MISSING_DAILY_ATTENDANCE_RECORDS:
    'Some working days have no daily attendance record.',
  INCOMPLETE_ATTENDANCE_RECORDS:
    'Some attendance records are incomplete. Correct them before finalizing.',
  ON_LEAVE_WITHOUT_APPROVED_LEAVE:
    'An on-leave day has no approved leave request.',
  CONFLICTING_APPROVED_LEAVES:
    'Conflicting approved leave requests exist for the same day.',
  UNPAID_LEAVE_DEDUCTED: 'Approved unpaid leave was deducted.',
  MISSING_SALARY_CONFIGURATION: 'Salary configuration is missing for this period.',
  SALARY_CONFIGURATION_GAP: 'Salary configuration has a coverage gap.',
  OVERLAPPING_SALARY_CONFIGURATION: 'Salary configurations overlap.',
  INCONSISTENT_CURRENCY: 'Salary configurations use inconsistent currencies.',
  INVALID_SALARY_COMPONENT_AMOUNT: 'A salary component amount is invalid.',
  INVALID_PAYROLL_UNITS: 'Payroll attendance units are invalid.',
  AMOUNT_OVERFLOW: 'A payroll amount exceeds the supported precision.',
  ATTENDANCE_NOT_LOCKED_THROUGH_PERIOD_END:
    'Attendance is not payroll locked through the end of this period.',
}

export function formatMoney(
  value: Decimal | null | undefined,
  currency?: string | null,
): string {
  if (value === null || value === undefined) return '—'

  const numeric = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(numeric)) return '—'

  try {
    return new Intl.NumberFormat('en-US', {
      style: currency ? 'currency' : 'decimal',
      currency: currency || undefined,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(numeric)
  } catch {
    return numeric.toFixed(2)
  }
}

export function formatUnits(value: Decimal | null | undefined): string {
  if (value === null || value === undefined) return '—'

  const numeric = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(numeric)) return '—'

  return new Intl.NumberFormat('en-US', {
    minimumFractionDigits: 0,
    maximumFractionDigits: 2,
  }).format(numeric)
}

export function formatMonth(year: number, month: number): string {
  if (!Number.isInteger(year) || !Number.isInteger(month)) return '—'
  return new Intl.DateTimeFormat('en-US', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(year, month - 1, 1)))
}

export function labelStatus(status: string): string {
  return status
    .replaceAll('_', ' ')
    .toLowerCase()
    .replace(/^./, (letter) => letter.toUpperCase())
}

export function labelWarning(code: string): string {
  return WARNING_LABELS[code] ?? code.replaceAll('_', ' ').toLowerCase()
}

export function isValidYearMonth(year: number, month: number): boolean {
  return (
    Number.isInteger(year) &&
    year >= 2000 &&
    year <= 2100 &&
    Number.isInteger(month) &&
    month >= 1 &&
    month <= 12
  )
}

export function isValidMoneyInput(value: string): boolean {
  return /^\d+(?:\.\d{1,2})?$/.test(value.trim())
}

export function isValidIsoDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return (
    !Number.isNaN(date.getTime()) &&
    date.toISOString().slice(0, 10) === value &&
    value >= '2000-01-01' &&
    value <= '2100-12-31'
  )
}
