import type {
  PageResponse,
  PayrollPeriodResponse,
  PayrollPreviewResponse,
  PayrollRecordResponse,
  SalaryConfigurationResponse,
} from '../api/payrollApi'

export function payrollPage<T>(
  content: T[],
  overrides: Partial<PageResponse<T>> = {},
): PageResponse<T> {
  return {
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: 1,
    first: true,
    last: true,
    ...overrides,
  }
}

export const sampleConfiguration: SalaryConfigurationResponse = {
  id: 30,
  employeeId: 11,
  employeeCode: 'EMP-001',
  employeeName: 'Ada Lovelace',
  currency: 'USD',
  paymentFrequency: 'MONTHLY',
  basicSalary: '22000.00',
  attendanceUnitsPerMonth: 22,
  effectiveFrom: '2026-01-01',
  effectiveTo: null,
  active: true,
  version: 3,
  components: [
    { id: 40, type: 'EARNING', name: 'Allowance', amount: '1000.00' },
  ],
}

export const samplePreview: PayrollPreviewResponse = {
  year: 2026,
  month: 6,
  formulaVersion: '1.0',
  formulaDescription: 'Gross less deductions and unpaid absence.',
  attendancePayrollLockThrough: '2026-06-30',
  employeeCount: 1,
  employees: [
    {
      employeeId: 11,
      employeeCode: 'EMP-001',
      employeeName: 'Ada Lovelace',
      status: 'READY',
      currency: 'USD',
      basicSalary: '22000.00',
      attendanceUnitsPerMonth: 22,
      payableUnits: '20.50',
      unpaidAbsenceUnits: '1.50',
      totalEarnings: '23000.00',
      grossAmount: '23000.00',
      unpaidAbsenceDeduction: '1500.00',
      totalDeductions: '2000.00',
      netAmount: '21000.00',
      statusCounts: { PRESENT: 20, HALF_DAY: 1 },
      lines: [
        { type: 'EARNING', name: 'Allowance', amount: '1000.00' },
      ],
      warnings: ['MISSING_DAILY_ATTENDANCE_RECORDS'],
      errors: [],
    },
  ],
  periodWarnings: [],
}

export const samplePeriod: PayrollPeriodResponse = {
  id: 50,
  year: 2026,
  month: 6,
  status: 'FINALIZED',
  employeeCount: 1,
  netTotal: '21000.00',
  finalizedAt: '2026-06-30T18:00:00Z',
  finalizedBy: 'admin@example.com',
  markedPaidAt: null,
  markedPaidBy: null,
  version: 1,
}

export const sampleRecord: PayrollRecordResponse = {
  id: 60,
  periodId: 50,
  year: 2026,
  month: 6,
  employeeId: 11,
  employeeCode: 'EMP-001',
  employeeName: 'Ada Lovelace',
  status: 'FINALIZED',
  currency: 'USD',
  formulaVersion: '1.0',
  salaryEffectiveFrom: '2026-01-01',
  salaryEffectiveTo: null,
  attendancePayrollLockThrough: '2026-06-30',
  basicSalary: '22000.00',
  attendanceUnitsPerMonth: 22,
  payableUnits: '20.50',
  unpaidAbsenceUnits: '1.50',
  totalEarnings: '23000.00',
  grossAmount: '23000.00',
  unpaidAbsenceDeduction: '1500.00',
  totalDeductions: '2000.00',
  netAmount: '21000.00',
  lines: [{ type: 'EARNING', name: 'Allowance', amount: '1000.00' }],
  warnings: ['MISSING_DAILY_ATTENDANCE_RECORDS'],
}
