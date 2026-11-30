import { describe, expect, it } from 'vitest'
import {
  formatMonth,
  formatPercentage,
  formatReportDate,
  formatReportMoney,
  isValidDateRange,
  isValidIsoDate,
  isValidYearMonth,
  labelStatus,
} from './reportingUi'

describe('reportingUi', () => {
  it('validates ISO dates and ranges', () => {
    expect(isValidIsoDate('2026-01-01')).toBe(true)
    expect(isValidIsoDate('2026-1-1')).toBe(false)
    expect(isValidIsoDate('bad')).toBe(false)
    expect(isValidDateRange('2026-01-01', '2026-01-31')).toBe(true)
    expect(isValidDateRange('2026-02-01', '2026-01-31')).toBe(false)
    expect(isValidDateRange('', '2026-01-31')).toBe(true)
  })

  it('validates year/month', () => {
    expect(isValidYearMonth(2026, 1)).toBe(true)
    expect(isValidYearMonth(2026, 13)).toBe(false)
    expect(isValidYearMonth(1999, 1)).toBe(false)
  })

  it('formats percentage with null as No records and zero distinctly', () => {
    expect(formatPercentage(null)).toBe('No records')
    expect(formatPercentage(undefined)).toBe('No records')
    expect(formatPercentage(0)).toBe('0.00%')
    expect(formatPercentage(12.345)).toBe('12.35%')
  })

  it('formats money from strings without losing precision', () => {
    expect(formatReportMoney('1000.20', 'USD')).toContain('1,000.20')
    expect(formatReportMoney('0.00')).toBe('0.00')
    expect(formatReportMoney(null)).toBe('—')
  })

  it('formats dates, months, and statuses', () => {
    expect(formatReportDate('2026-01-02')).toBe('2026-01-02')
    expect(formatReportDate(null)).toBe('—')
    expect(formatMonth(2026, 1)).toBe('January 2026')
    expect(labelStatus('PAID')).toBe('Marked paid outside system')
    expect(labelStatus('ON_LEAVE')).toBe('On leave')
  })
})
