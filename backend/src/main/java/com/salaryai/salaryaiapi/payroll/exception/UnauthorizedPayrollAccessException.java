package com.salaryai.salaryaiapi.payroll.exception;

public class UnauthorizedPayrollAccessException extends RuntimeException {

    public static final String MESSAGE = "Payroll access is not allowed for this session.";

    public UnauthorizedPayrollAccessException() {
        super(MESSAGE);
    }
}
