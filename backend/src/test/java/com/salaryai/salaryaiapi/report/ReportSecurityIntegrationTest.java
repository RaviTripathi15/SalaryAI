package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import com.salaryai.salaryaiapi.payroll.PayrollRecordRepository;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ReportSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository attendanceSettingsRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    @Autowired
    private SalaryConfigurationRepository salaryConfigurationRepository;

    @Autowired
    private PayrollPeriodRepository payrollPeriodRepository;

    @Autowired
    private PayrollRecordRepository payrollRecordRepository;

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void organizationACannotReadOrExportOrganizationBData() throws Exception {
        Organization organizationA = ReportTestFixtures.organization(
                organizationRepository, "tenant-a");
        Organization organizationB = ReportTestFixtures.organization(
                organizationRepository, "tenant-b");
        MockHttpSession sessionB = ReportTestFixtures.session(organizationB);
        ReportTestFixtures.settings(attendanceSettingsRepository, organizationA);
        Employee secret = ReportTestFixtures.employee(
                employeeRepository, organizationA, "SECRET-A",
                EmploymentStatus.ACTIVE, "Confidential", "Engineer",
                LocalDate.of(2024, 1, 1));
        ReportTestFixtures.daily(dailyAttendanceRepository, organizationA, secret,
                LocalDate.of(2026, 6, 1), AttendanceStatus.PRESENT, 480, 0, 60);
        var period = ReportTestFixtures.period(
                payrollPeriodRepository, organizationA,
                ReportTestFixtures.YEAR, ReportTestFixtures.MONTH,
                PayrollStatus.FINALIZED);
        var configuration = ReportTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organizationA, secret,
                new BigDecimal("10000.00"));
        ReportTestFixtures.payrollRecord(
                payrollRecordRepository, organizationA, period, secret, configuration,
                PayrollStatus.FINALIZED,
                new BigDecimal("5000.00"), new BigDecimal("500.00"),
                new BigDecimal("5000.00"), new BigDecimal("500.00"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees/summary")
                        .session(sessionB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployees").value(0));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(sessionB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(sessionB)
                        .param("year", String.valueOf(ReportTestFixtures.YEAR))
                        .param("month", String.valueOf(ReportTestFixtures.MONTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeCount").value(0))
                .andExpect(jsonPath("$.netTotal").value("0.00"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/daily")
                        .session(sessionB)
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30")
                        .param("employeeId", secret.getId().toString()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/monthly")
                        .session(sessionB)
                        .param("year", "2026")
                        .param("month", "6")
                        .param("employeeId", secret.getId().toString()))
                .andExpect(status().isNotFound());

        MvcResult export = mockMvc.perform(
                        get(ReportTestFixtures.PATH + "/exports/employees.xlsx")
                                .session(sessionB))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(export.getResponse().getContentType()).contains("spreadsheetml.sheet");
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                export.getResponse().getContentAsByteArray()))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            assertThat(workbook.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(1);
            for (org.apache.poi.ss.usermodel.Row row : workbook.getSheetAt(0)) {
                for (Cell cell : row) {
                    if (cell.getCellType() == CellType.STRING) {
                        assertThat(cell.getStringCellValue()).doesNotContain("SECRET-A");
                    }
                }
            }
        }
    }

    @Test
    void crossTenantAttendanceExportRejectsForeignEmployee() throws Exception {
        Organization organizationA = ReportTestFixtures.organization(
                organizationRepository, "export-tenant-a");
        Organization organizationB = ReportTestFixtures.organization(
                organizationRepository, "export-tenant-b");
        Employee foreign = ReportTestFixtures.employee(
                employeeRepository, organizationA, "EXPORT-SECRET",
                EmploymentStatus.ACTIVE, "Confidential", "Engineer",
                LocalDate.of(2024, 1, 1));
        MockHttpSession sessionB = ReportTestFixtures.session(organizationB);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/exports/attendance.xlsx")
                        .session(sessionB)
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30")
                        .param("employeeId", foreign.getId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees/summary"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(ReportTestFixtures.PATH + "/exports/payroll.xlsx")
                        .param("year", "2026")
                        .param("month", "6"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void platformAdminIsDeniedOrganizationReports() throws Exception {
        MockHttpSession admin = ReportTestFixtures.adminSession();
        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees").session(admin))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(admin)
                        .param("year", "2026")
                        .param("month", "6"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ReportTestFixtures.PATH + "/exports/employees.xlsx")
                        .session(admin))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidDateRangesAndOversizedPagesAreRejected() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "validation");
        MockHttpSession session = ReportTestFixtures.session(organization);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", "2026-06-30")
                        .param("toDate", "2026-06-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("From date must not be after to date."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/daily")
                        .session(session)
                        .param("fromDate", "2025-01-01")
                        .param("toDate", "2026-01-02"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid date range."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("page", "1000001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid page index."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("Page size must be between 1 and 100."));
    }

    @Test
    void safeErrorMessagesMatchFrontendAllowlist() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "safe-messages");
        MockHttpSession session = ReportTestFixtures.session(organization);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Employee status is invalid."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30")
                        .param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Attendance status is invalid."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(session)
                        .param("year", "1999")
                        .param("month", "6"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid year or month."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/history")
                        .session(session)
                        .param("fromYear", "2026")
                        .param("fromMonth", "12")
                        .param("toYear", "2026")
                        .param("toMonth", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error")
                        .value("From year/month must not be after to year/month."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/exports/unsupported.xlsx")
                        .session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Report type is not supported."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/exports/payroll.xlsx")
                        .session(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid year or month."));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/daily")
                        .session(session)
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30")
                        .param("employeeId", "999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Report not found."));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ReportValidator.exportRows(10_001))
                .isInstanceOf(com.salaryai.salaryaiapi.report.exception
                        .ReportExportTooLargeException.class)
                .hasMessage("Report result is too large. Narrow the filters and retry.");
    }
}
