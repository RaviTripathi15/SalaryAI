import { describe, expect, it } from 'vitest'
import {
  attendanceErrorMessage,
  formatClock,
  formatDate,
  formatInstant,
  formatMinutes,
  hasStatus,
  isAbortError,
  monthKey,
  monthLabel,
  pageSummary,
  parseUtcDateTimeLocal,
  shiftMonth,
  statusBadgeClass,
  toUtcDateTimeLocal,
} from './attendanceUi'

describe('attendance UI helpers', () => {
  it('formats dates, months and minutes', () => {
    expect(formatDate('2026-06-15T09:00:00Z')).toBe('2026-06-15')
    expect(formatDate(null)).toBe('—')
    expect(monthKey('2026-06-15')).toBe('2026-06')
    expect(shiftMonth('2026-01', -1)).toBe('2025-12')
    expect(shiftMonth('2026-12', 1)).toBe('2027-01')
    expect(monthLabel('2026-06')).toBe('June 2026')
    expect(formatMinutes(0)).toBe('0m')
    expect(formatMinutes(45)).toBe('45m')
    expect(formatMinutes(480)).toBe('8h')
    expect(formatMinutes(495)).toBe('8h 15m')
  })

  it('formats instants and local times safely', () => {
    expect(formatClock('09:30:00')).toBe('09:30')
    expect(formatClock(null)).toBe('—')
    expect(formatInstant('2026-06-15T09:00:00Z')).toContain('15 Jun')
    expect(formatInstant('not-a-date')).toBe('not-a-date')
  })

  it('round-trips correction form values as UTC regardless of browser timezone', () => {
    expect(toUtcDateTimeLocal('2026-06-15T09:00:00Z')).toBe('2026-06-15T09:00')
    expect(toUtcDateTimeLocal(null)).toBe('')
    expect(toUtcDateTimeLocal('not-a-date')).toBe('')
    expect(parseUtcDateTimeLocal('2026-06-15T14:30')).toBe('2026-06-15T14:30:00.000Z')
    expect(parseUtcDateTimeLocal('2026-02-30T14:30')).toBeNull()
    expect(parseUtcDateTimeLocal('')).toBeNull()
  })

  it('classifies statuses and errors', () => {
    expect(statusBadgeClass('PRESENT')).toContain('employee-badge-active')
    expect(statusBadgeClass('LATE')).toContain('employee-badge-inactive')
    expect(statusBadgeClass('ABSENT')).toContain('employee-badge-absent')
    expect(hasStatus({ status: 409 }, 409)).toBe(true)
    expect(hasStatus(new Error('x'), 409)).toBe(false)
    expect(isAbortError({ name: 'AbortError' })).toBe(true)
    expect(attendanceErrorMessage(new Error('Safe message'), 'Fallback')).toBe('Safe message')
    expect(attendanceErrorMessage(new Error('   '), 'Fallback')).toBe('Fallback')
  })

  it('summarizes pages', () => {
    expect(pageSummary(0, 20, 0, 'records')).toBe('No records found')
    expect(pageSummary(1, 20, 35, 'records')).toBe('Showing 21–35 of 35 records')
  })
})
