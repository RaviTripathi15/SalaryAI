package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.attendance.AttendanceQueryService;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollRecordRepository;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ReportIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    @Autowired
    private AttendanceQueryService attendanceQueryService;

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void employeeSummaryAndDepartmentCountsRespectTenantAndStatus() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "summary");
        MockHttpSession session = ReportTestFixtures.session(organization);
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-A1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 15));
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-A2",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2025, 3, 1));
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-A3",
                EmploymentStatus.INACTIVE, null, null,
                LocalDate.of(2023, 7, 1));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees/summary")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployees").value(3))
                .andExpect(jsonPath("$.activeEmployees").value(2))
                .andExpect(jsonPath("$.inactiveEmployees").value(1));

        MvcResult result = mockMvc.perform(
                        get(ReportTestFixtures.PATH + "/employees/departments")
                                .session(session))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode departments = objectMapper.readTree(
                result.getResponse().getContentAsString());
        assertThat(departments.size()).isEqualTo(2);
        JsonNode engineering = departments.get(0);
        assertThat(engineering.get("department").asString()).isEqualTo("Engineering");
        assertThat(engineering.get("total").asLong()).isEqualTo(2);
        assertThat(engineering.get("active").asLong()).isEqualTo(2);
        assertThat(engineering.get("inactive").asLong()).isEqualTo(0);
        JsonNode unknown = departments.get(1);
        assertThat(unknown.get("department").asString())
                .isEqualTo(ReportValidator.UNKNOWN_DEPARTMENT);
        assertThat(unknown.get("total").asLong()).isEqualTo(1);
        assertThat(unknown.get("inactive").asLong()).isEqualTo(1);
    }

    @Test
    void employeeFiltersAndPaginationReturnSafeProjections() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "filters");
        MockHttpSession session = ReportTestFixtures.session(organization);
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-B1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 10));
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-B2",
                EmploymentStatus.ACTIVE, "Human Resources", "Partner",
                LocalDate.of(2025, 5, 20));
        ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-B3",
                EmploymentStatus.INACTIVE, null, null,
                LocalDate.of(2026, 1, 5));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("search", "report-b1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].employeeCode").value("REPORT-B1"))
                .andExpect(jsonPath("$.content[0].fullName").value("Report Tester REPORT-B1"))
                .andExpect(jsonPath("$.content[0].department").value("Engineering"))
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.content[0].organizationId").doesNotExist())
                .andExpect(jsonPath("$.content[0].organization").doesNotExist());

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("department", ReportValidator.UNKNOWN_DEPARTMENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].employeeCode").value("REPORT-B3"))
                .andExpect(jsonPath("$.content[0].department")
                        .value(ReportValidator.UNKNOWN_DEPARTMENT));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("status", "ACTIVE")
                        .param("fromDate", "2025-01-01")
                        .param("toDate", "2025-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].employeeCode").value("REPORT-B2"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees")
                        .session(session)
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.content[0].employeeCode").value("REPORT-B2"));
    }

    @Test
    void attendanceSummaryAndDailyRowsMatchAuthoritativeRepository()
            throws Exception {

        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "attendance");
        MockHttpSession session = ReportTestFixtures.session(organization);
        ReportTestFixtures.settings(attendanceSettingsRepository, organization);
        Employee employee = ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-C1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));
        LocalDate from = LocalDate.of(2026, 6, 1);
        LocalDate to = LocalDate.of(2026, 6, 30);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, employee,
                from, AttendanceStatus.PRESENT, 480, 0, 60);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, employee,
                from.plusDays(1), AttendanceStatus.LATE, 420, 30, 60);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, employee,
                from.plusDays(2), AttendanceStatus.HALF_DAY, 240, 0, 30);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, employee,
                from.plusDays(3), AttendanceStatus.ON_LEAVE, 0, 0, 0);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, employee,
                from.plusDays(4), AttendanceStatus.HOLIDAY, 0, 0, 0);

        long derived = attendanceQueryService.deriveAbsences(
                organization.getId(), List.of(employee.getId()), from, to).size();
        MvcResult summary = mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", from.toString())
                        .param("toDate", to.toString()))
                .andExpect(status().isOk())
                // Five persisted rows plus every unpunched Mon-Fri day in June.
                .andExpect(jsonPath("$.totalRecords").value(5 + derived))
                .andExpect(jsonPath("$.unfilteredTotalRecords").value(5 + derived))
                .andExpect(jsonPath("$.PRESENT").value(1))
                .andExpect(jsonPath("$.LATE").value(1))
                .andExpect(jsonPath("$.HALF_DAY").value(1))
                .andExpect(jsonPath("$.ON_LEAVE").value(1))
                .andExpect(jsonPath("$.HOLIDAY").value(1))
                .andExpect(jsonPath("$.ABSENT").value(derived))
                .andExpect(jsonPath("$.chargeableDays").value(4 + derived))
                .andExpect(jsonPath("$.presentEquivalentDays").value(3))
                .andExpect(jsonPath("$.statusFilter").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();
        JsonNode summaryNode = objectMapper.readTree(
                summary.getResponse().getContentAsString());
        // Three present-equivalent days over all chargeable days; HOLIDAY is excluded.
        BigDecimal expectedPercentage = BigDecimal.valueOf(300)
                .divide(BigDecimal.valueOf(4 + derived), 2, java.math.RoundingMode.HALF_UP);
        assertThat(summaryNode.get("attendancePercentage").decimalValue())
                .isEqualByComparingTo(expectedPercentage);

        Map<AttendanceStatus, Long> authoritative = new java.util.EnumMap<>(
                AttendanceStatus.class);
        for (DailyAttendanceRepository.StatusCount row
                : dailyAttendanceRepository.countByStatus(
                        organization.getId(), null, from, to)) {
            authoritative.put(row.getStatus(), row.getTotal());
        }
        for (AttendanceStatus value : AttendanceStatus.values()) {
            long expected = authoritative.getOrDefault(value, 0L)
                    + (value == AttendanceStatus.ABSENT ? derived : 0L);
            assertThat(summaryNode.get(value.name()).asLong()).isEqualTo(expected);
        }

        // A status filter changes displayed rows/counts, never the percentage basis.
        MvcResult filtered = mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", from.toString())
                        .param("toDate", to.toString())
                        .param("status", "PRESENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusFilter").value("PRESENT"))
                .andExpect(jsonPath("$.totalRecords").value(1))
                .andExpect(jsonPath("$.PRESENT").value(1))
                .andExpect(jsonPath("$.ABSENT").value(0))
                .andReturn();
        JsonNode filteredNode = objectMapper.readTree(
                filtered.getResponse().getContentAsString());
        assertThat(filteredNode.get("attendancePercentage").decimalValue())
                .isEqualByComparingTo(expectedPercentage);

        MvcResult absentFiltered = mockMvc.perform(
                        get(ReportTestFixtures.PATH + "/attendance/summary")
                                .session(session)
                                .param("fromDate", from.toString())
                                .param("toDate", to.toString())
                                .param("status", "ABSENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusFilter").value("ABSENT"))
                .andExpect(jsonPath("$.totalRecords").value(derived))
                .andExpect(jsonPath("$.ABSENT").value(derived))
                .andExpect(jsonPath("$.PRESENT").value(0))
                .andExpect(jsonPath("$.chargeableDays").value(4 + derived))
                .andReturn();
        assertThat(objectMapper.readTree(absentFiltered.getResponse().getContentAsString())
                .get("attendancePercentage").decimalValue())
                .isEqualByComparingTo(expectedPercentage);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", from.toString())
                        .param("toDate", to.toString())
                        .param("status", "HOLIDAY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecords").value(1))
                .andExpect(jsonPath("$.HOLIDAY").value(1))
                .andExpect(jsonPath("$.ABSENT").value(0))
                .andExpect(jsonPath("$.chargeableDays").value(4 + derived));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/daily")
                        .session(session)
                        .param("fromDate", from.toString())
                        .param("toDate", to.toString())
                        .param("status", "PRESENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].workDate").value(from.toString()))
                .andExpect(jsonPath("$.content[0].workedMinutes").value(480))
                .andExpect(jsonPath("$.content[0].lateMinutes").value(0))
                .andExpect(jsonPath("$.content[0].breakMinutes").value(60))
                .andExpect(jsonPath("$.content[0].calculationPolicy").value("STRICT"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/monthly")
                        .session(session)
                        .param("year", "2026")
                        .param("month", "6")
                        .param("employeeId", employee.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.year").value(2026))
                .andExpect(jsonPath("$.month").value(6))
                .andExpect(jsonPath("$.statusCounts.PRESENT").value(1))
                .andExpect(jsonPath("$.statusCounts.LATE").value(1))
                .andExpect(jsonPath("$.statusCounts.HALF_DAY").value(1))
                .andExpect(jsonPath("$.statusCounts.ABSENT").value(derived))
                .andExpect(jsonPath("$.presentDays").value(3));
    }

    @Test
    void payrollAggregationUsesFinalizedSnapshotsAndSurvivesProfileUpdate()
            throws Exception {

        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "payroll");
        MockHttpSession session = ReportTestFixtures.session(organization);
        Employee first = ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-D1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));
        Employee second = ReportTestFixtures.employee(
                employeeRepository, organization, "REPORT-D2",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));
        PayrollPeriod period = ReportTestFixtures.period(
                payrollPeriodRepository, organization,
                ReportTestFixtures.YEAR, ReportTestFixtures.MONTH,
                PayrollStatus.FINALIZED);
        var firstConfig = ReportTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, first,
                new BigDecimal("10000.00"));
        var secondConfig = ReportTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, second,
                new BigDecimal("6000.00"));

        PayrollRecord finalized = ReportTestFixtures.payrollRecord(
                payrollRecordRepository, organization, period, first, firstConfig,
                PayrollStatus.FINALIZED,
                new BigDecimal("5000.00"), new BigDecimal("500.00"),
                new BigDecimal("5000.00"), new BigDecimal("500.00"));
        PayrollRecord paid = ReportTestFixtures.payrollRecord(
                payrollRecordRepository, organization, period, second, secondConfig,
                PayrollStatus.PAID,
                new BigDecimal("3000.00"), new BigDecimal("300.00"),
                new BigDecimal("3000.00"), new BigDecimal("300.00"));
        assertThat(finalized.getId()).isNotNull();
        assertThat(paid.getId()).isNotNull();

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(session)
                        .param("year", String.valueOf(ReportTestFixtures.YEAR))
                        .param("month", String.valueOf(ReportTestFixtures.MONTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodStatus").value("FINALIZED"))
                .andExpect(jsonPath("$.draftPeriod").value(false))
                .andExpect(jsonPath("$.employeeCount").value(2))
                .andExpect(jsonPath("$.grossTotal").value("8000.00"))
                .andExpect(jsonPath("$.deductionsTotal").value("800.00"))
                .andExpect(jsonPath("$.netTotal").value("7200.00"))
                // DRAFT is a period-level flag, never a record count.
                .andExpect(jsonPath("$.statusCounts.DRAFT").doesNotExist())
                .andExpect(jsonPath("$.statusCounts.FINALIZED").value(1))
                .andExpect(jsonPath("$.statusCounts.PAID").value(1));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/records")
                        .session(session)
                        .param("year", String.valueOf(ReportTestFixtures.YEAR))
                        .param("month", String.valueOf(ReportTestFixtures.MONTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].grossAmount").value("5000.00"))
                .andExpect(jsonPath("$.content[1].netAmount").value("2700.00"))
                .andExpect(jsonPath("$.content[1].payrollPeriodStatus").value("FINALIZED"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/components")
                        .session(session)
                        .param("year", String.valueOf(ReportTestFixtures.YEAR))
                        .param("month", String.valueOf(ReportTestFixtures.MONTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("EARNING"))
                .andExpect(jsonPath("$[0].name").value("Base Pay"))
                .andExpect(jsonPath("$[0].amount").value("8000.00"))
                .andExpect(jsonPath("$[0].count").value(2))
                .andExpect(jsonPath("$[1].type").value("DEDUCTION"))
                .andExpect(jsonPath("$[1].name").value("Tax"))
                .andExpect(jsonPath("$[1].amount").value("800.00"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/history")
                        .session(session)
                        .param("fromYear", "2026")
                        .param("fromMonth", "1")
                        .param("toYear", "2026")
                        .param("toMonth", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].year").value(2026))
                .andExpect(jsonPath("$.content[0].month").value(6))
                .andExpect(jsonPath("$.content[0].employeeCount").value(2))
                .andExpect(jsonPath("$.content[0].netTotal").value("7200.00"));

        MvcResult profile = mockMvc.perform(
                        get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andReturn();
        long version = objectMapper.readTree(profile.getResponse().getContentAsString())
                .get("version").asLong();
        var csrf = ReportTestFixtures.csrf(mockMvc);
        mockMvc.perform(put(ReportTestFixtures.PROFILE_PATH)
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Report Renamed",
                                "email", "renamed-report@example.com",
                                "phone", "5559999",
                                "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Report Renamed"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/records")
                        .session(session)
                        .param("year", String.valueOf(ReportTestFixtures.YEAR))
                        .param("month", String.valueOf(ReportTestFixtures.MONTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].grossAmount").value("5000.00"))
                .andExpect(jsonPath("$.content[1].netAmount").value("2700.00"));
        payrollRecordRepository.findById(finalized.getId()).orElseThrow();
        assertThat(payrollRecordRepository.findById(paid.getId()).orElseThrow()
                .getNetAmount()).isEqualByComparingTo("2700.00");
    }

    @Test
    void emptyOrganizationReturnsEmptyPagesAndNullPercentage() throws Exception {
        LocalDate defaultTo = LocalDate.now();
        LocalDate defaultFrom = defaultTo.minusDays(ReportValidator.MAX_RANGE_DAYS - 1);
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "empty");
        MockHttpSession session = ReportTestFixtures.session(organization);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session)
                        .param("fromDate", "2026-06-01")
                        .param("toDate", "2026-06-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecords").value(0))
                .andExpect(jsonPath("$.attendancePercentage").value(org.hamcrest.Matchers.nullValue()));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(session)
                        .param("year", "2026")
                        .param("month", "6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodStatus").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.draftPeriod").value(false))
                .andExpect(jsonPath("$.statusCounts.DRAFT").doesNotExist())
                .andExpect(jsonPath("$.employeeCount").value(0))
                .andExpect(jsonPath("$.netTotal").value("0.00"));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/records")
                        .session(session)
                        .param("year", "2026")
                        .param("month", "6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(session))
                .andExpect(status().isOk())
                // Default window is bounded by MAX_RANGE_DAYS, not a century.
                .andExpect(jsonPath("$.fromDate").value(defaultFrom.toString()))
                .andExpect(jsonPath("$.toDate").value(defaultTo.toString()))
                .andExpect(jsonPath("$.totalRecords").value(0));

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/history")
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }
}
