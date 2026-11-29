package com.salaryai.salaryaiapi.payroll.exception;

public class InvalidPayrollRequestException extends RuntimeException {

    public InvalidPayrollRequestException(String message) {
        super(message);
    }
}
