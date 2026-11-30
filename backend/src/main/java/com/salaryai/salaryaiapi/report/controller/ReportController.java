package com.salaryai.salaryaiapi.report.controller;

import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.dto.MonthlySummaryResponse;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.report.ReportRequestContext;
import com.salaryai.salaryaiapi.report.ReportService;
import com.salaryai.salaryaiapi.report.ReportValidator;
import com.salaryai.salaryaiapi.report.XlsxReportWriter;
import com.salaryai.salaryaiapi.report.dto.AttendanceDailyReportRow;
import com.salaryai.salaryaiapi.report.dto.AttendanceSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.DepartmentSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.EmployeeReportRow;
import com.salaryai.salaryaiapi.report.dto.EmployeeSummaryResponse;
import com.salaryai.salaryaiapi.report.dto.PayrollComponentReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollHistoryReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollRecordReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollSummaryResponse;
import com.salaryai.salaryaiapi.report.exception.InvalidReportRequestException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

/** Thin, read-only reporting API. All tenant identity comes from the session. */
@RestController
@RequestMapping("/api/v1/organizations/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/employees/summary")
    public EmployeeSummaryResponse employeeSummary(Authentication authentication) {
        return reportService.employeeSummary(
                ReportRequestContext.organizationId(authentication));
    }

    @GetMapping("/employees/departments")
    public List<DepartmentSummaryResponse> employeeDepartments(
            Authentication authentication) {

        return reportService.departmentSummary(
                ReportRequestContext.organizationId(authentication));
    }

    @GetMapping("/employees")
    public PageResponse<EmployeeReportRow> employees(
            Authentication authentication,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "department", required = false) String department,
            @RequestParam(name = "fromDate", required = false) LocalDate fromDate,
            @RequestParam(name = "toDate", required = false) LocalDate toDate,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {

        return reportService.employees(
                ReportRequestContext.organizationId(authentication),
                search, parseEmployeeStatus(status), department, fromDate, toDate, page, size);
    }

    @GetMapping("/attendance/summary")
    public AttendanceSummaryResponse attendanceSummary(
            Authentication authentication,
            @RequestParam(name = "fromDate", required = false) LocalDate fromDate,
            @RequestParam(name = "toDate", required = false) LocalDate toDate,
            @RequestParam(name = "employeeId", required = false) Long employeeId,
            @RequestParam(name = "status", required = false) String status) {

        return reportService.attendanceSummary(
                ReportRequestContext.organizationId(authentication),
                fromDate, toDate, employeeId, parseAttendanceStatus(status));
    }

    @GetMapping("/attendance/daily")
    public PageResponse<AttendanceDailyReportRow> attendanceDaily(
            Authentication authentication,
            @RequestParam(name = "fromDate", required = false) LocalDate fromDate,
            @RequestParam(name = "toDate", required = false) LocalDate toDate,
            @RequestParam(name = "employeeId", required = false) Long employeeId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {

        return reportService.attendanceDaily(
                ReportRequestContext.organizationId(authentication),
                fromDate, toDate, employeeId, parseAttendanceStatus(status), page, size);
    }

    @GetMapping("/attendance/monthly")
    public MonthlySummaryResponse attendanceMonthly(
            Authentication authentication,
            @RequestParam(name = "year") int year,
            @RequestParam(name = "month") int month,
            @RequestParam(name = "employeeId", required = false) Long employeeId) {

        return reportService.attendanceMonthly(
                ReportRequestContext.organizationId(authentication),
                employeeId, year, month);
    }

    @GetMapping("/payroll/summary")
    public PayrollSummaryResponse payrollSummary(
            Authentication authentication,
            @RequestParam(name = "year") int year,
            @RequestParam(name = "month") int month) {

        return reportService.payrollSummary(
                ReportRequestContext.organizationId(authentication), year, month);
    }

    @GetMapping("/payroll/records")
    public PageResponse<PayrollRecordReportRow> payrollRecords(
            Authentication authentication,
            @RequestParam(name = "year") int year,
            @RequestParam(name = "month") int month,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {

        return reportService.payrollRecords(
                ReportRequestContext.organizationId(authentication),
                year, month, page, size);
    }

    @GetMapping("/payroll/components")
    public List<PayrollComponentReportRow> payrollComponents(
            Authentication authentication,
            @RequestParam(name = "year") int year,
            @RequestParam(name = "month") int month) {

        return reportService.payrollComponents(
                ReportRequestContext.organizationId(authentication), year, month);
    }

    @GetMapping("/payroll/history")
    public PageResponse<PayrollHistoryReportRow> payrollHistory(
            Authentication authentication,
            @RequestParam(name = "fromYear", required = false) Integer fromYear,
            @RequestParam(name = "fromMonth", required = false) Integer fromMonth,
            @RequestParam(name = "toYear", required = false) Integer toYear,
            @RequestParam(name = "toMonth", required = false) Integer toMonth,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {

        return reportService.payrollHistory(
                ReportRequestContext.organizationId(authentication),
                fromYear == null ? ReportValidator.MIN_DATE.getYear() : fromYear,
                fromMonth == null ? ReportValidator.MIN_DATE.getMonthValue() : fromMonth,
                toYear == null ? ReportValidator.MAX_DATE.getYear() : toYear,
                toMonth == null ? ReportValidator.MAX_DATE.getMonthValue() : toMonth,
                page, size);
    }

    @GetMapping("/exports/{type}.xlsx")
    public ResponseEntity<byte[]> export(
            Authentication authentication,
            @PathVariable("type") String type,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "department", required = false) String department,
            @RequestParam(name = "fromDate", required = false) LocalDate fromDate,
            @RequestParam(name = "toDate", required = false) LocalDate toDate,
            @RequestParam(name = "employeeId", required = false) Long employeeId,
            @RequestParam(name = "year", required = false) Integer year,
            @RequestParam(name = "month", required = false) Integer month) throws IOException {

        Long organizationId = ReportRequestContext.organizationId(authentication);
        byte[] content;
        String exportType;

        switch (type) {
            case "employees" -> {
                exportType = type;
                content = reportService.exportEmployees(
                        organizationId, search, parseEmployeeStatus(status),
                        department, fromDate, toDate);
            }
            case "attendance" -> {
                exportType = type;
                content = reportService.exportAttendance(
                        organizationId, fromDate, toDate, employeeId,
                        parseAttendanceStatus(status));
            }
            case "payroll" -> {
                exportType = type;
                if (year == null || month == null) {
                    throw new InvalidReportRequestException("Invalid year or month.");
                }
                content = reportService.exportPayroll(organizationId, year, month);
            }
            default -> throw new InvalidReportRequestException("Report type is not supported.");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(XlsxReportWriter.CONTENT_TYPE));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(exportType + "-report-" + LocalDate.now() + ".xlsx")
                .build());

        return ResponseEntity.ok().headers(headers).body(content);
    }

    private static EmploymentStatus parseEmployeeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return EmploymentStatus.valueOf(status.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidReportRequestException("Employee status is invalid.");
        }
    }

    private static AttendanceStatus parseAttendanceStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AttendanceStatus.valueOf(status.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidReportRequestException("Attendance status is invalid.");
        }
    }
}
