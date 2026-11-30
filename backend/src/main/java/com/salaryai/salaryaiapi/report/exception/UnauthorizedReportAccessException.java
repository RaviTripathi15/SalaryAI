package com.salaryai.salaryaiapi.report.exception;

/** Missing organization identity from the authenticated session. Maps to HTTP 403. */
public class UnauthorizedReportAccessException extends RuntimeException {

    public static final String MESSAGE = "Invalid request.";

    public UnauthorizedReportAccessException() {
        super(MESSAGE);
    }
}
