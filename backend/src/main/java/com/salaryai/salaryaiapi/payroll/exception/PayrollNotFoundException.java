package com.salaryai.salaryaiapi.payroll.exception;

public class PayrollNotFoundException extends RuntimeException {

    public static final String MESSAGE = "Payroll record was not found.";

    public PayrollNotFoundException() {
        super(MESSAGE);
    }
}
