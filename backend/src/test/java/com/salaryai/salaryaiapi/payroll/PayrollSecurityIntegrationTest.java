package com.salaryai.salaryaiapi.payroll;

import tools.jackson.databind.ObjectMapper;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodRequest;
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PayrollSecurityIntegrationTest {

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
    private PayrollPeriodService periodService;

    @Autowired
    private PayrollPeriodRepository periodRepository;

    @Autowired
    private PayrollRecordRepository recordRepository;

    private Organization organization;
    private MockHttpSession session;
    private Long periodId;
    private Long recordId;
    private Long configurationId;

    @AfterEach
    void tearDown() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        organization = PayrollTestFixtures.organization(organizationRepository, "security");
        var employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-SEC-1");
        session = PayrollTestFixtures.session(organization);
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        configurationId = PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("10000.00"), 22).getId();
        PayrollTestFixtures.workingDayAttendance(
                dailyAttendanceRepository, organization, employee);

        periodService.finalizePeriod(
                organization.getId(), organization.getEmail(),
                new PayrollPeriodRequest(
                        PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH));
        periodId = periodRepository.findByOrganizationIdAndYearAndMonth(
                        organization.getId(),
                        PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)
                .orElseThrow().getId();
        recordId = recordRepository
                .findAllByOrganizationIdAndPeriodId(organization.getId(), periodId)
                .get(0).getId();
    }

    @Test
    void unauthenticatedAccessIsRejected() throws Exception {
        mockMvc.perform(get(PayrollTestFixtures.PATH + "/periods"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(PayrollTestFixtures.PATH + "/records/" + recordId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void platformAdminIsDeniedOrganizationPayrollAccess() throws Exception {
        MockHttpSession admin = PayrollTestFixtures.adminSession();

        mockMvc.perform(get(PayrollTestFixtures.PATH + "/periods").session(admin))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(PayrollTestFixtures.PATH + "/records/" + recordId)
                        .session(admin))
                .andExpect(status().isForbidden());

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/finalize")
                        .session(admin)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "year", PayrollTestFixtures.YEAR,
                                "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isForbidden());
    }

    @Test
    void crossTenantReadsAndWritesAreNotFound() throws Exception {
        Organization other = PayrollTestFixtures.organization(organizationRepository, "other");
        MockHttpSession otherSession = PayrollTestFixtures.session(other);

        mockMvc.perform(get(PayrollTestFixtures.PATH + "/salary-configurations/"
                        + configurationId).session(otherSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PayrollTestFixtures.PATH + "/records/" + recordId)
                        .session(otherSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PayrollTestFixtures.PATH + "/periods/" + periodId + "/records")
                        .session(otherSession))
                .andExpect(status().isNotFound());

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/" + periodId
                        + "/mark-paid")
                        .session(otherSession)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", 0))))
                .andExpect(status().isNotFound());
    }

    @Test
    void mutationsRequireCsrfToken() throws Exception {
        mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/preview")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "year", PayrollTestFixtures.YEAR,
                                "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isForbidden());

        var csrf = PayrollTestFixtures.csrf(mockMvc);
        mockMvc.perform(post(PayrollTestFixtures.PATH + "/periods/preview")
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(PayrollTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "year", PayrollTestFixtures.YEAR,
                                "month", PayrollTestFixtures.MONTH))))
                .andExpect(status().isOk());
    }

    @Test
    void organizationIdentityComesOnlyFromAuthenticatedSession() throws Exception {
        Organization other = PayrollTestFixtures.organization(organizationRepository, "spoof");
        MockHttpSession otherSession = PayrollTestFixtures.session(other);

        JsonNodePage page = readHistory(otherSession);
        org.assertj.core.api.Assertions.assertThat(page.totalElements).isZero();

        JsonNodePage own = readHistory(session);
        org.assertj.core.api.Assertions.assertThat(own.totalElements).isEqualTo(1);
    }

    private JsonNodePage readHistory(MockHttpSession session) throws Exception {
        String body = mockMvc.perform(
                        get(PayrollTestFixtures.PATH + "/periods").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var node = objectMapper.readTree(body);
        return new JsonNodePage(node.path("totalElements").asLong());
    }

    private record JsonNodePage(long totalElements) {
    }
}
