package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.attendance.AttendanceQueryService;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.attendance.HolidayRepository;
import com.salaryai.salaryaiapi.attendance.LeaveRequestRepository;
import com.salaryai.salaryaiapi.attendance.LeaveTypeRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Regressions for honest status semantics, bounded aggregation and derived absences. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ReportAggregationRegressionTest {

    private static final LocalDate FROM = LocalDate.of(2026, 6, 1);
    private static final LocalDate TO = LocalDate.of(2026, 6, 7);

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
    private HolidayRepository holidayRepository;

    @Autowired
    private LeaveTypeRepository leaveTypeRepository;

    @Autowired
    private LeaveRequestRepository leaveRequestRepository;

    @Autowired
    private PayrollPeriodRepository payrollPeriodRepository;

    @Autowired
    private AttendanceQueryService attendanceQueryService;

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void derivedAbsencesIgnoreNonWorkingDaysHolidaysApprovedLeaveAndOtherTenants()
            throws Exception {

        Fixture fixture = tenantWithMissingRows();

        // Monday present, Tuesday unrecorded, Wednesday holiday, Thursday leave,
        // Friday recorded as HOLIDAY, weekend non-working.
        List<LocalDate> firstEmployeeAbsences = attendanceQueryService.deriveAbsences(
                fixture.organization().getId(), List.of(fixture.first().getId()), FROM, TO)
                .stream().map(AttendanceQueryService.DerivedAbsence::workDate).toList();
        assertThat(firstEmployeeAbsences).containsExactly(LocalDate.of(2026, 6, 2));

        MvcResult summary = mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(fixture.session())
                        .param("fromDate", FROM.toString())
                        .param("toDate", TO.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.PRESENT").value(1))
                .andExpect(jsonPath("$.HOLIDAY").value(1))
                .andExpect(jsonPath("$.ABSENT").value(5))
                .andExpect(jsonPath("$.totalRecords").value(7))
                .andExpect(jsonPath("$.derivedAbsentDays").value(5))
                .andExpect(jsonPath("$.chargeableDays").value(6))
                .andReturn();
        JsonNode node = objectMapper.readTree(summary.getResponse().getContentAsString());
        assertThat(node.get("attendancePercentage").decimalValue())
                .isEqualByComparingTo("16.67");

        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(fixture.session())
                        .param("fromDate", FROM.toString())
                        .param("toDate", TO.toString())
                        .param("employeeId", fixture.first().getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ABSENT").value(1))
                .andExpect(jsonPath("$.HOLIDAY").value(1))
                .andExpect(jsonPath("$.chargeableDays").value(2))
                .andExpect(jsonPath("$.attendancePercentage").value(50.0));

        // Monthly semantics use the same derivation, including the organization view.
        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/monthly")
                        .session(fixture.session())
                        .param("year", "2026")
                        .param("month", "6")
                        .param("employeeId", fixture.first().getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCounts.ABSENT").value(18));

        // A second tenant only sees its own employees' derived absences.
        Organization other = ReportTestFixtures.organization(
                organizationRepository, "other-tenant");
        ReportTestFixtures.settings(attendanceSettingsRepository, other);
        ReportTestFixtures.employee(employeeRepository, other, "OTHER-1",
                EmploymentStatus.ACTIVE, "Other", "Clerk", LocalDate.of(2024, 1, 1));
        MockHttpSession otherSession = ReportTestFixtures.session(other);
        mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(otherSession)
                        .param("fromDate", FROM.toString())
                        .param("toDate", TO.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ABSENT").value(5))
                .andExpect(jsonPath("$.PRESENT").value(0));
    }

    @Test
    void statusFiltersChangeDisplayedCountsButKeepTheFullDistributionPercentage()
            throws Exception {

        Fixture fixture = tenantWithMissingRows();
        BigDecimal expected = BigDecimal.valueOf(100)
                .divide(BigDecimal.valueOf(6), 2, RoundingMode.HALF_UP);

        MvcResult absent = mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(fixture.session())
                        .param("fromDate", FROM.toString())
                        .param("toDate", TO.toString())
                        .param("status", "ABSENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusFilter").value("ABSENT"))
                .andExpect(jsonPath("$.totalRecords").value(5))
                .andExpect(jsonPath("$.PRESENT").value(0))
                .andExpect(jsonPath("$.ABSENT").value(5))
                .andExpect(jsonPath("$.unfilteredTotalRecords").value(7))
                .andExpect(jsonPath("$.chargeableDays").value(6))
                .andReturn();
        assertThat(objectMapper.readTree(absent.getResponse().getContentAsString())
                .get("attendancePercentage").decimalValue()).isEqualByComparingTo(expected);

        MvcResult present = mockMvc.perform(get(ReportTestFixtures.PATH + "/attendance/summary")
                        .session(fixture.session())
                        .param("fromDate", FROM.toString())
                        .param("toDate", TO.toString())
                        .param("status", "PRESENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecords").value(1))
                .andExpect(jsonPath("$.ABSENT").value(0))
                .andReturn();
        assertThat(objectMapper.readTree(present.getResponse().getContentAsString())
                .get("attendancePercentage").decimalValue()).isEqualByComparingTo(expected);
    }

    @Test
    void draftPeriodIsAPeriodFlagAndNeverARecordCount() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "draft-flag");
        MockHttpSession session = ReportTestFixtures.session(organization);
        ReportTestFixtures.period(payrollPeriodRepository, organization, 2026, 6,
                PayrollStatus.DRAFT);

        mockMvc.perform(get(ReportTestFixtures.PATH + "/payroll/summary")
                        .session(session)
                        .param("year", "2026")
                        .param("month", "6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodStatus").value("DRAFT"))
                .andExpect(jsonPath("$.draftPeriod").value(true))
                .andExpect(jsonPath("$.statusCounts.DRAFT").doesNotExist())
                .andExpect(jsonPath("$.statusCounts.FINALIZED").value(0))
                .andExpect(jsonPath("$.statusCounts.PAID").value(0));
    }

    @Test
    void groupedDepartmentResultsAreCapped() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "bounded-groups");
        MockHttpSession session = ReportTestFixtures.session(organization);
        for (int index = 0; index < ReportValidator.MAX_LIST_SIZE + 1; index++) {
            ReportTestFixtures.employee(
                    employeeRepository, organization,
                    String.format("GROUP-%03d", index), EmploymentStatus.ACTIVE,
                    String.format("Department-%03d", index), "Clerk",
                    LocalDate.of(2024, 1, 1));
        }

        mockMvc.perform(get(ReportTestFixtures.PATH + "/employees/summary").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEmployees").value(ReportValidator.MAX_LIST_SIZE + 1))
                .andExpect(jsonPath("$.activeEmployees").value(ReportValidator.MAX_LIST_SIZE + 1));

        MvcResult result = mockMvc.perform(
                        get(ReportTestFixtures.PATH + "/employees/departments").session(session))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).size())
                .isEqualTo(ReportValidator.MAX_LIST_SIZE);
    }

    private Fixture tenantWithMissingRows() {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "absence-regression");
        MockHttpSession session = ReportTestFixtures.session(organization);
        ReportTestFixtures.settings(attendanceSettingsRepository, organization);
        Employee first = ReportTestFixtures.employee(
                employeeRepository, organization, "ABSENCE-1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));
        Employee second = ReportTestFixtures.employee(
                employeeRepository, organization, "ABSENCE-2",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));

        ReportTestFixtures.daily(dailyAttendanceRepository, organization, first,
                FROM, AttendanceStatus.PRESENT, 480, 0, 60);
        ReportTestFixtures.daily(dailyAttendanceRepository, organization, first,
                LocalDate.of(2026, 6, 5), AttendanceStatus.HOLIDAY, 0, 0, 0);
        ReportTestFixtures.holiday(holidayRepository, organization, "Fixture holiday",
                LocalDate.of(2026, 6, 3));
        ReportTestFixtures.approvedLeave(
                leaveTypeRepository, leaveRequestRepository, organization, first,
                LocalDate.of(2026, 6, 4), LocalDate.of(2026, 6, 4));

        return new Fixture(organization, session, first, second);
    }

    private record Fixture(
            Organization organization,
            MockHttpSession session,
            Employee first,
            Employee second) {
    }
}
