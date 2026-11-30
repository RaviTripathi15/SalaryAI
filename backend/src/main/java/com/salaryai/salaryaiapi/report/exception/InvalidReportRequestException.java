package com.salaryai.salaryaiapi.report.exception;

/** Bounded, validated report parameters. Maps to HTTP 400. */
public class InvalidReportRequestException extends RuntimeException {

    public InvalidReportRequestException(String message) {
        super(message);
    }
}
