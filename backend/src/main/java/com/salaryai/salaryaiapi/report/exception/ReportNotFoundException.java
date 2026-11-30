package com.salaryai.salaryaiapi.report.exception;

/** Cross-tenant or unknown record lookup. Maps to HTTP 404. */
public class ReportNotFoundException extends RuntimeException {

    public static final String MESSAGE = "Report not found.";

    public ReportNotFoundException() {
        super(MESSAGE);
    }
}
