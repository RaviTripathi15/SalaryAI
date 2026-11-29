package com.salaryai.salaryaiapi.payroll;

/**
 * Payroll lifecycle. PAID means the organization marked the record as paid
 * outside this system; it is never proof of a bank transfer.
 */
public enum PayrollStatus {
    DRAFT,
    FINALIZED,
    PAID
}
