package com.salaryai.salaryaiapi.report.dto;

import java.time.LocalDate;

/** Safe employee projection. No organization id or password hash is exposed. */
public record EmployeeReportRow(
        Long id,
        String employeeCode,
        String fullName,
        String workEmail,
        String department,
        String designation,
        String employmentStatus,
        LocalDate joiningDate) {
}
