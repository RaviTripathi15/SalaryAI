package com.salaryai.salaryaiapi.report.dto;

import java.time.LocalDate;

/** Daily attendance projection used by both the list endpoint and XLSX export. */
public record AttendanceDailyReportRow(
        LocalDate workDate,
        String employeeCode,
        String fullName,
        String status,
        int workedMinutes,
        int lateMinutes,
        int breakMinutes,
        String calculationPolicy) {
}
