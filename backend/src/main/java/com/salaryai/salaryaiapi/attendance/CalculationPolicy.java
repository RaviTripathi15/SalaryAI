package com.salaryai.salaryaiapi.attendance;

/**
 * Organization-level policy applied when daily attendance is calculated.
 * These accessors encode only the behavior already documented here; no new
 * payroll rule is introduced retroactively.
 */
public enum CalculationPolicy {
    /** One check-in/check-out pair per work date; late arrivals are reported. */
    STANDARD,
    /** Multiple check-in/check-out pairs are allowed by policy. */
    FLEXIBLE,
    /**
     * Strict pairing: a check-out without an open check-in, or before its
     * check-in, is rejected. A still-open check-in is represented by the
     * INCOMPLETE status because the domain has no separate ERROR status.
     */
    STRICT;

    public boolean allowsMultiplePairs() {
        return this != STANDARD;
    }

    public boolean treatsUnmatchedPunchAsError() {
        return this == STRICT;
    }
}
