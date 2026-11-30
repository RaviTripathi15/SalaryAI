package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.attendance.AttendanceSettings;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.CalculationPolicy;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationRepository;
import com.salaryai.salaryaiapi.report.ReportTestFixtures;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Explicit two-tenant proof for profile and settings. The endpoints derive the
 * tenant from the authenticated principal; injected organizationId values must
 * never change the target record.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class OrganizationTenantIsolationIntegrationTest {

    private static final String PROFILE_PATH = ReportTestFixtures.PROFILE_PATH;
    private static final String SETTINGS_PATH = "/api/v1/organizations/settings";
    private static final String SALARY_PATH =
            "/api/v1/organizations/payroll/salary-configurations";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AttendanceSettingsRepository attendanceSettingsRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private SalaryConfigurationRepository salaryConfigurationRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void organizationACannotReadOrModifyOrganizationBProfile() throws Exception {
        Organization tenantA = ReportTestFixtures.organization(organizationRepository, "iso-a");
        Organization tenantB = ReportTestFixtures.organization(organizationRepository, "iso-b");
        MockHttpSession sessionA = ReportTestFixtures.session(tenantA);
        String originalEmailA = tenantA.getEmail();
        String originalEmailB = tenantB.getEmail();

        // An injected tenant identifier is ignored; A sees only A's profile.
        mockMvc.perform(get(PROFILE_PATH)
                        .session(sessionA)
                        .param("organizationId", tenantB.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(originalEmailA));

        String changedEmailA = "iso-a-updated-" + tenantA.getId() + "@example.com";
        Map<String, Object> payload = Map.of(
                "organizationId", tenantB.getId(),
                "name", "Tenant A Renamed",
                "email", changedEmailA,
                "phone", "5550199",
                "version", profileVersion(sessionA));

        performCsrfWrite(put(PROFILE_PATH), sessionA, payload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(changedEmailA));

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT email FROM organizations WHERE id = ?",
                String.class, tenantA.getId())).isEqualTo(changedEmailA);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT email FROM organizations WHERE id = ?",
                String.class, tenantB.getId())).isEqualTo(originalEmailB);

        mockMvc.perform(get(PROFILE_PATH).session(ReportTestFixtures.session(tenantB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(originalEmailB));
    }

    @Test
    void organizationACannotReadOrModifyOrganizationBSettings() throws Exception {
        Organization tenantA = ReportTestFixtures.organization(
                organizationRepository, "iso-settings-a");
        Organization tenantB = ReportTestFixtures.organization(
                organizationRepository, "iso-settings-b");
        settings(tenantA, "UTC");
        settings(tenantB, "Asia/Tokyo");
        MockHttpSession sessionA = ReportTestFixtures.session(tenantA);

        // An injected tenant identifier is ignored; A sees only A's settings.
        mockMvc.perform(get(SETTINGS_PATH)
                        .session(sessionA)
                        .param("organizationId", tenantB.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendanceTimeZoneId").value("UTC"));

        // The settings view is strictly read-only, including with an injected tenant id.
        Map<String, Object> payload = Map.of(
                "organizationId", tenantB.getId(),
                "attendanceTimeZoneId", "Pacific/Kiritimati");
        performCsrfWrite(put(SETTINGS_PATH), sessionA, payload)
                .andExpect(status().isMethodNotAllowed());

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT time_zone_id FROM attendance_settings WHERE organization_id = ?",
                String.class, tenantA.getId())).isEqualTo("UTC");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT time_zone_id FROM attendance_settings WHERE organization_id = ?",
                String.class, tenantB.getId())).isEqualTo("Asia/Tokyo");

        mockMvc.perform(get(SETTINGS_PATH).session(ReportTestFixtures.session(tenantB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendanceTimeZoneId").value("Asia/Tokyo"));
    }

    @Test
    void platformAdminAndUnauthenticatedAccessAreDenied() throws Exception {
        Organization tenant = ReportTestFixtures.organization(
                organizationRepository, "iso-denial");

        mockMvc.perform(get(PROFILE_PATH).session(ReportTestFixtures.adminSession()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(SETTINGS_PATH).session(ReportTestFixtures.adminSession()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(PROFILE_PATH))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(SETTINGS_PATH))
                .andExpect(status().isUnauthorized());

        Map<String, Object> payload = Map.of(
                "name", "Denied Update",
                "email", "denied-update@example.com",
                "phone", "5550188",
                "version", 0L);
        performCsrfWrite(put(PROFILE_PATH), ReportTestFixtures.adminSession(), payload)
                .andExpect(status().isForbidden());
        performCsrfWrite(put(SETTINGS_PATH), ReportTestFixtures.adminSession(), Map.of())
                .andExpect(status().isForbidden());

        // Supply CSRF so these assertions exercise authentication denial
        // rather than the earlier CSRF filter rejection.
        var csrf = ReportTestFixtures.csrf(mockMvc);
        mockMvc.perform(put(PROFILE_PATH)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put(SETTINGS_PATH)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void csrfIsEnforcedForStateChangingProfileAndSettingsRequests() throws Exception {
        Organization tenant = ReportTestFixtures.organization(
                organizationRepository, "iso-csrf");
        MockHttpSession session = ReportTestFixtures.session(tenant);
        Map<String, Object> profilePayload = Map.of(
                "name", "CSRF Blocked",
                "email", "csrf-blocked@example.com",
                "phone", "5550177",
                "version", profileVersion(session));

        mockMvc.perform(put(PROFILE_PATH)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(profilePayload)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(SETTINGS_PATH)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of())))
                .andExpect(status().isForbidden());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM organizations WHERE id = ?",
                String.class, tenant.getId())).isEqualTo(tenant.getName());
    }

    @Test
    void tenantOwnedResourceIdsStillUseGenericNotFound() throws Exception {
        Organization tenantA = ReportTestFixtures.organization(organizationRepository, "iso-id-a");
        Organization tenantB = ReportTestFixtures.organization(organizationRepository, "iso-id-b");
        Employee employeeB = ReportTestFixtures.employee(
                employeeRepository, tenantB, "ISO-B-1",
                EmploymentStatus.ACTIVE, "Engineering", "Engineer",
                LocalDate.of(2024, 1, 1));
        var configurationB = ReportTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, tenantB, employeeB, new BigDecimal("5000.00"));
        MockHttpSession sessionA = ReportTestFixtures.session(tenantA);

        mockMvc.perform(get(SALARY_PATH + "/" + configurationB.getId()).session(sessionA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Payroll record was not found."));

        Map<String, Object> payload = Map.of(
                "version", configurationB.getVersion(),
                "currency", "USD",
                "paymentFrequency", "MONTHLY",
                "basicSalary", "6000.00",
                "attendanceUnitsPerMonth", 22,
                "effectiveFrom", "2024-01-01",
                "components", java.util.List.of(Map.of(
                        "type", "EARNING", "name", "Base Pay", "amount", "6000.00")));
        performCsrfWrite(put(SALARY_PATH + "/" + configurationB.getId()), sessionA, payload)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error")
                        .value("Payroll record was not found."));

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT basic_salary FROM salary_configurations WHERE id = ?",
                BigDecimal.class, configurationB.getId()))
                .isEqualByComparingTo("5000.00");
    }

    private AttendanceSettings settings(Organization organization, String timeZoneId) {
        return attendanceSettingsRepository.saveAndFlush(new AttendanceSettings(
                organization,
                timeZoneId,
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI"));
    }

    private long profileVersion(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get(PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("version").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions performCsrfWrite(
            MockHttpServletRequestBuilder builder,
            MockHttpSession session,
            Map<String, Object> payload) throws Exception {

        var csrf = ReportTestFixtures.csrf(mockMvc);
        return mockMvc.perform(builder
                .session(session)
                .cookie(csrf.cookie())
                .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload)));
    }
}
