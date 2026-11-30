package com.salaryai.salaryaiapi.payroll;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.attendance.Holiday;
import com.salaryai.salaryaiapi.attendance.HolidayRepository;
import com.salaryai.salaryaiapi.attendance.LeaveRequest;
import com.salaryai.salaryaiapi.attendance.LeaveRequestRepository;
import com.salaryai.salaryaiapi.attendance.LeaveStatus;
import com.salaryai.salaryaiapi.attendance.LeaveType;
import com.salaryai.salaryaiapi.attendance.LeaveTypeRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PayrollIntegrationTest {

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
    private SalaryConfigurationRepository salaryConfigurationRepository;

    private Organization organization;
    private Employee employee;
    private MockHttpSession session;

    @AfterEach
    void tearDown() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() throws Exception {
        organization = PayrollTestFixtures.organization(organizationRepository, "integration");
        employee = PayrollTestFixtures.employee(employeeRepository, organization, "PAY-INT-1");
        session = PayrollTestFixtures.session(organization);

        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);

        SalaryConfiguration configuration = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("22000.00"), 22);
        configuration.replaceComponents(List.of(
                new SalaryComponent(
                        organization, SalaryComponentType.EARNING,
                        "Allowance", new BigDecimal("1000.00")),
                new SalaryComponent(
                        organization, SalaryComponentType.DEDUCTION,
                        "Organization-defined deduction", new BigDecimal("500.00"))));
        salaryConfigurationRepository.saveAndFlush(configuration);

        holidayRepository.saveAndFlush(new Holiday(
                organization, "Company holiday",
                LocalDate.of(2026, 6, 5), "Company holiday", "default"));

        LeaveType leaveType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Approved leave", true, true));
        LeaveRequest leave = new LeaveRequest(
                organization, employee, leaveType,
                LocalDate.of(2026, 6, 4), LocalDate.of(2026, 6, 4),
                "Approved absence");
        leave.decide(LeaveStatus.APPROVED, "admin@example.com");
        leaveRequestRepository.saveAndFlush(leave);

        for (LocalDate date = PayrollTestFixtures.MONTH_START;
             !date.isAfter(PayrollTestFixtures.MONTH_END);
             date = date.plusDays(1)) {

            boolean workingDay = date.getDayOfWeek().getValue() <= 5;
            if (!workingDay || date.getDayOfMonth() == 4 || date.getDayOfMonth() == 5) {
                continue;
            }
            AttendanceStatus status = switch (date.getDayOfMonth()) {
                case 2 -> AttendanceStatus.ABSENT;
                case 3 -> AttendanceStatus.HALF_DAY;
                case 8 -> AttendanceStatus.LATE;
                default -> AttendanceStatus.PRESENT;
            };
            PayrollTestFixtures.daily(
                    dailyAttendanceRepository, organization, employee, date, status);
        }
    }

    @Test
    void previewUsesAuthoritativeAttendanceWithoutChargingLeaveHolidaysOrWeekends()
            throws Exception {

        JsonNode preview = postJson(
                "/periods/preview",
                Map.of("year", PayrollTestFixtures.YEAR, "month", PayrollTestFixtures.MONTH),
                session, 200);

        assertThat(preview.path("formulaVersion").asText()).isEqualTo("2.0");
        assertThat(preview.path("employeeCount").asInt()).isEqualTo(1);
        assertThat(preview.path("periodWarnings")).isEmpty();

        JsonNode row = preview.path("employees").get(0);
        assertThat(row.path("status").asText()).isEqualTo("READY");
        assertMoney(row.path("payableUnits"), "20.50");
        assertMoney(row.path("unpaidAbsenceUnits"), "1.50");
        assertThat(row.path("warnings").toString()).doesNotContain("UNPAID_LEAVE_DEDUCTED");
        assertMoney(row.path("grossAmount"), "23000.00");
        assertMoney(row.path("unpaidAbsenceDeduction"), "1500.00");
        assertMoney(row.path("totalDeductions"), "2000.00");
        assertMoney(row.path("netAmount"), "21000.00");
        assertThat(row.path("errors")).isEmpty();
        assertThat(row.path("statusCounts").path("ON_LEAVE").asLong()).isEqualTo(1);
        assertThat(row.path("statusCounts").path("HOLIDAY").asLong()).isEqualTo(1);
        assertThat(row.path("statusCounts").path("WEEK_OFF").asLong()).isEqualTo(8);
        assertThat(row.path("statusCounts").path("ABSENT").asLong()).isEqualTo(1);
        assertThat(row.path("statusCounts").path("HALF_DAY").asLong()).isEqualTo(1);
    }

    @Test
    void finalizationCreatesSnapshotsHistoryPayslipAndExternalPaidMarker() throws Exception {
        JsonNode period = postJson(
                "/periods/finalize",
                Map.of("year", PayrollTestFixtures.YEAR, "month", PayrollTestFixtures.MONTH),
                session, 200);

        assertThat(period.path("status").asText()).isEqualTo("FINALIZED");
        assertThat(period.path("employeeCount").asInt()).isEqualTo(1);
        assertMoney(period.path("netTotal"), "21000.00");
        long periodId = period.path("id").asLong();

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        MvcResult duplicate = mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/finalize")
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("year", PayrollTestFixtures.YEAR,
                                        "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isConflict())
                .andReturn();
        assertThat(duplicate.getResponse().getContentAsString())
                .contains("already finalized");

        long recordId = firstRecordId(periodId);
        JsonNode payslip = getJson("/records/" + recordId, session, 200);
        assertMoney(payslip.path("netAmount"), "21000.00");
        assertThat(payslip.path("formulaVersion").asText()).isEqualTo("2.0");
        assertThat(payslip.path("status").asText()).isEqualTo("FINALIZED");
        assertThat(payslip.path("employeeCode").asText()).isEqualTo("PAY-INT-1");
        assertThat(payslip.path("employeeName").asText()).isEqualTo("Payroll Tester");
        assertMoney(payslip.path("paidLeaveUnits"), "1.00");
        assertMoney(payslip.path("unpaidLeaveUnits"), "0.00");
        assertThat(payslip.path("lines").toString()).contains("Allowance");
        assertThat(payslip.path("lines").toString())
                .contains("Organization-defined deduction");
        assertThat(payslip.path("segments")).hasSize(1);
        JsonNode segment = payslip.path("segments").get(0);
        assertThat(segment.path("sequence").asInt()).isEqualTo(1);
        assertThat(segment.path("from").asText()).isEqualTo("2026-06-01");
        assertThat(segment.path("to").asText()).isEqualTo("2026-07-01");
        assertMoney(segment.path("chargeableUnits"), "22.00");
        assertMoney(segment.path("payableUnits"), "20.50");
        assertMoney(segment.path("unpaidAbsenceUnits"), "1.50");
        assertMoney(segment.path("paidLeaveUnits"), "1.00");
        assertMoney(segment.path("netAmount"), "21000.00");

        SalaryConfiguration stored = salaryConfigurationRepository
                .findAllByOrganizationIdAndEmployeeIdOrderByEffectiveFromDesc(
                        organization.getId(), employee.getId())
                .get(0);
        stored.update(
                "USD", PaymentFrequency.MONTHLY, new BigDecimal("30000.00"), 22,
                LocalDate.of(2024, 1, 1), null, true);
        salaryConfigurationRepository.saveAndFlush(stored);

        JsonNode unchanged = getJson("/records/" + recordId, session, 200);
        assertMoney(unchanged.path("netAmount"), "21000.00");
        assertMoney(unchanged.path("basicSalary"), "22000.00");

        JsonNode paid = postJson(
                "/periods/" + periodId + "/mark-paid",
                Map.of("version", period.path("version").asLong()),
                session, 200);
        assertThat(paid.path("status").asText()).isEqualTo("PAID");
        assertThat(paid.path("markedPaidBy").asText()).isEqualTo(organization.getEmail());
        assertThat(getJson("/records/" + recordId, session, 200)
                .path("status").asText()).isEqualTo("PAID");

        JsonNode history = getJson("/periods?page=0&size=20", session, 200);
        assertThat(history.path("content").get(0).path("id").asLong()).isEqualTo(periodId);
        assertThat(history.path("content").get(0).path("status").asText()).isEqualTo("PAID");
    }

    @Test
    void missingSalaryConfigurationAndUnlockedAttendanceBlockFinalization() throws Exception {
        Organization other = PayrollTestFixtures.organization(organizationRepository, "blocked");
        Employee otherEmployee = PayrollTestFixtures.employee(
                employeeRepository, other, "PAY-BLOCK-1");
        PayrollTestFixtures.settings(attendanceSettingsRepository, other, null);
        MockHttpSession otherSession = PayrollTestFixtures.session(other);

        JsonNode preview = postJson(
                "/periods/preview",
                Map.of("year", PayrollTestFixtures.YEAR, "month", PayrollTestFixtures.MONTH),
                otherSession, 200);

        assertThat(preview.path("periodWarnings").toString())
                .contains("ATTENDANCE_NOT_LOCKED_THROUGH_PERIOD_END");
        JsonNode row = preview.path("employees").get(0);
        assertThat(row.path("status").asText()).isEqualTo("BLOCKED");
        assertThat(row.path("errors").toString()).contains("MISSING_SALARY_CONFIGURATION");

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        MvcResult result = mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/finalize")
                        .session(otherSession)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("year", PayrollTestFixtures.YEAR,
                                        "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isConflict())
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
                .contains("Attendance must be payroll locked");

        Organization unlocked = PayrollTestFixtures.organization(
                organizationRepository, "blocked-config");
        PayrollTestFixtures.employee(employeeRepository, unlocked, "PAY-BLOCK-2");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, unlocked, PayrollTestFixtures.MONTH_END);
        MockHttpSession unlockedSession = PayrollTestFixtures.session(unlocked);
        var blockedCsrf = PayrollTestFixtures.csrf(mockMvc);
        MvcResult blocked = mockMvc.perform(
                        post(PayrollTestFixtures.PATH + "/periods/finalize")
                                .session(unlockedSession)
                                .cookie(blockedCsrf.cookie())
                                .header(PayrollTestFixtures.CSRF_HEADER, blockedCsrf.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                        Map.of("year", PayrollTestFixtures.YEAR,
                                                "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isConflict())
                .andReturn();
        assertThat(blocked.getResponse().getContentAsString()).contains("Review the preview");

        Map<String, Object> overlappingPayload = new java.util.HashMap<>();
        overlappingPayload.put("employeeId", otherEmployee.getId());
        overlappingPayload.put("currency", "USD");
        overlappingPayload.put("paymentFrequency", "MONTHLY");
        overlappingPayload.put("basicSalary", "10000.00");
        overlappingPayload.put("attendanceUnitsPerMonth", 22);
        overlappingPayload.put("effectiveFrom", "2024-01-01");
        overlappingPayload.put("effectiveTo", null);
        overlappingPayload.put("components", List.of());
        String overlappingRequest = objectMapper.writeValueAsString(overlappingPayload);
        // A second configuration should be rejected once a first one exists.
        PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, other, otherEmployee,
                new BigDecimal("10000.00"), 22);
        var overlapCsrf = PayrollTestFixtures.csrf(mockMvc);
        MvcResult overlap = mockMvc.perform(
                        post(PayrollTestFixtures.PATH + "/salary-configurations")
                                .session(otherSession)
                                .cookie(overlapCsrf.cookie())
                                .header(PayrollTestFixtures.CSRF_HEADER, overlapCsrf.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(overlappingRequest))
                .andExpect(status().isConflict())
                .andReturn();
        assertThat(overlap.getResponse().getContentAsString()).contains("overlaps");
    }

    private long firstRecordId(long periodId) throws Exception {
        JsonNode records = getJson("/periods/" + periodId + "/records?page=0&size=20", session, 200);
        return records.path("content").get(0).path("id").asLong();
    }

    private JsonNode getJson(String path, MockHttpSession session, int expectedStatus)
            throws Exception {

        MvcResult result = mockMvc.perform(
                        get(PayrollTestFixtures.PATH + path).session(session))
                .andExpect(expectedStatus == 200
                        ? status().isOk()
                        : status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(
            String path, Object body, MockHttpSession session, int expectedStatus)
            throws Exception {

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        MvcResult result = mockMvc.perform(post(PayrollTestFixtures.PATH + path)
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(expectedStatus == 200
                        ? status().isOk()
                        : status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static void assertMoney(JsonNode node, String expected) {
        assertThat(new BigDecimal(node.asText())).isEqualByComparingTo(expected);
    }

}
