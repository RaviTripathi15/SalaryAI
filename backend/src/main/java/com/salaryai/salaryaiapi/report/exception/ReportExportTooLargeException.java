package com.salaryai.salaryaiapi.report.exception;

/** Export limit exceeded. Maps to HTTP 400 with a safe, non-sensitive message. */
public class ReportExportTooLargeException extends RuntimeException {

    public static final int MAX_EXPORT_ROWS = 10_000;
    public static final String MESSAGE =
            "Report result is too large. Narrow the filters and retry.";

    public ReportExportTooLargeException() {
        super(MESSAGE);
    }
}
