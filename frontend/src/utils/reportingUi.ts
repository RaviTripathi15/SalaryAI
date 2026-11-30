import { isAbortError } from './attendanceUi'

export { isAbortError }

export function reportingErrorMessage(error: unknown, fallback: string): string {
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

export function isValidIsoDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value
}

export function isValidDateRange(fromDate: string, toDate: string): boolean {
  if (!fromDate || !toDate) return true
  if (!isValidIsoDate(fromDate) || !isValidIsoDate(toDate)) return false
  return fromDate <= toDate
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

export function formatReportDate(value: string | null | undefined): string {
  if (!value) return '—'
  return isValidIsoDate(value.slice(0, 10)) ? value.slice(0, 10) : value
}

export function formatPercentage(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return 'No records'
  }
  return `${value.toFixed(2)}%`
}

export function formatReportMoney(
  value: string | number | null | undefined,
  currency?: string | null,
): string {
  if (value === null || value === undefined) return '—'
  const text = typeof value === 'number' ? String(value) : value.trim()
  if (!/^-?(?:\d+\.?\d*|\.\d+)$/.test(text)) return '—'

  const negative = text.startsWith('-')
  const normalized = negative ? text.slice(1) : text
  const [intPartRaw, fracRaw = ''] = normalized.split('.')
  const intPart = intPartRaw.replace(/^0+(?=\d)/, '') || '0'
  const frac = `${fracRaw}00`.slice(0, 2)
  const grouped = intPart.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  const sign = negative ? '-' : ''

  if (currency && /^[A-Z]{3}$/.test(currency)) {
    try {
      // Use Intl for symbol/code formatting when possible, but keep precision from string.
      const symbol = new Intl.NumberFormat('en-US', {
        style: 'currency',
        currency,
        currencyDisplay: 'narrowSymbol',
      })
        .formatToParts(0)
        .find((part) => part.type === 'currency')?.value
      if (symbol) return `${sign}${symbol}${grouped}.${frac}`
    } catch {
      // Fall back to code prefix below.
    }
    return `${sign}${currency} ${grouped}.${frac}`
  }

  return `${sign}${grouped}.${frac}`
}

export function labelStatus(status: string): string {
  if (status === 'PAID') return 'Marked paid outside system'
  return status
    .replaceAll('_', ' ')
    .toLowerCase()
    .replace(/^./, (letter) => letter.toUpperCase())
}

export function formatMonth(year: number, month: number): string {
  if (!isValidYearMonth(year, month)) return '—'
  return new Intl.DateTimeFormat('en-US', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(Date.UTC(year, month - 1, 1)))
}

export function csvSafeFilenamePart(value: string): string {
  return value.replace(/[^A-Za-z0-9_-]+/g, '-').replace(/^-+|-+$/g, '')
}
