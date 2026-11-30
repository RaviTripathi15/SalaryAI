package com.salaryai.salaryaiapi.audit;

import com.salaryai.salaryaiapi.attendance.AttendanceConfigurationService;
import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport;
import com.salaryai.salaryaiapi.attendance.AuditAction;
import com.salaryai.salaryaiapi.attendance.LeaveType;
import com.salaryai.salaryaiapi.attendance.LeaveTypeRepository;
import com.salaryai.salaryaiapi.attendance.dto.LeaveTypeRequest;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationLoginAuthenticationToken;
import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.organization.OrganizationProfileService;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.organization.OrganizationService;
import com.salaryai.salaryaiapi.organization.dto.OrganizationProfileUpdateRequest;
import com.salaryai.salaryaiapi.payroll.PaymentFrequency;
import com.salaryai.salaryaiapi.payroll.SalaryComponentType;
import com.salaryai.salaryaiapi.payroll.SalaryConfiguration;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationRepository;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationService;
import com.salaryai.salaryaiapi.payroll.dto.SalaryComponentRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationRequest;
import com.salaryai.salaryaiapi.report.ReportTestFixtures;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Database-backed audit proof. Every assertion reads the PostgreSQL audit table
 * with JdbcTemplate after the production service/controller call, so JPA
 * first-level cache cannot make a missing row appear present.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AuditPersistenceIntegrationTest {

    private static final String PROFILE_PATH = ReportTestFixtures.PROFILE_PATH;
    private static final String ATTENDANCE_PATH = "/api/v1/organizations/attendance";
    private static final String PAYROLL_PATH =
            "/api/v1/organizations/payroll/salary-configurations";
    private static final String ADMIN_PATH = "/api/v1/platform-admin/organizations";

    private static final String SECRET_PROFILE = "unit-secret-profile-value";
    private static final String SECRET_SALARY = "unit-secret-salary-value";
    private static final String SECRET_LEAVE = "unit-secret-leave-value";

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
    private EmployeeRepository employeeRepository;

    @Autowired
    private SalaryConfigurationRepository salaryConfigurationRepository;

    @Autowired
    private LeaveTypeRepository leaveTypeRepository;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private OrganizationProfileService organizationProfileService;

    @Autowired
    private SalaryConfigurationService salaryConfigurationService;

    @Autowired
    private AttendanceConfigurationService attendanceConfigurationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void createTransactionTemplate() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------------
    // Organization profile updates
    // ---------------------------------------------------------------------

    @Test
    void profileUpdatePersistsAuditRowWithoutSecrets() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-profile");
        MockHttpSession session = ReportTestFixtures.session(organization);
        long version = profileVersion(session);
        String actorEmail = organization.getEmail();
        String newEmail = "audit-profile-" + UUID.randomUUID().toString().substring(0, 8)
                + "@example.com";

        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "Audited Profile Org");
        payload.put("email", newEmail);
        payload.put("phone", "5550101");
        payload.put("version", version);
        payload.put("password", SECRET_PROFILE);
        payload.put("accessToken", SECRET_PROFILE);

        performCsrfWrite(put(PROFILE_PATH), session, payload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newEmail));

        entityManager.flush();
        Map<String, Object> row = singleAudit(
                organization.getId(), AuditAction.ORGANIZATION_PROFILE_UPDATED);
        assertThat(row.get("organization_id")).isEqualTo(organization.getId());
        assertThat(row.get("entity_type")).isEqualTo("ORGANIZATION");
        assertThat(row.get("entity_id")).isEqualTo(organization.getId());
        assertThat(row.get("actor")).isEqualTo(actorEmail);
        assertThat(row.get("detail")).isEqualTo("Organization profile updated.");
        assertNoSecret(row, SECRET_PROFILE);
    }

    @Test
    void staleProfileUpdateDoesNotPersistSuccessAudit() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-profile-stale");
        MockHttpSession session = ReportTestFixtures.session(organization);
        long version = profileVersion(session);
        String originalName = organization.getName();

        Map<String, Object> payload = Map.of(
                "name", "Must Not Persist",
                "email", "stale-audit@example.com",
                "phone", "5550102",
                "version", version - 1);

        performCsrfWrite(put(PROFILE_PATH), session, payload)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value("Organization profile changed. Reload it and try again."));

        assertNoAudits(organization.getId(), AuditAction.ORGANIZATION_PROFILE_UPDATED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM organizations WHERE id = ?",
                String.class, organization.getId())).isEqualTo(originalName);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void profileUpdateAuditRollsBackWithBusinessTransaction() {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-profile-rollback");
        try {
            authenticateOrganization(organization);

            assertThatThrownBy(() -> transactionTemplate.execute(status -> {
                organizationProfileService.updateProfile(
                        organization.getId(),
                        new OrganizationProfileUpdateRequest(
                                "Rolled Back Org",
                                "rolled-back-" + organization.getId() + "@example.com",
                                "5550103",
                                organization.getVersion()));
                throw new IllegalStateException("forced rollback");
            })).isInstanceOf(IllegalStateException.class);

            assertNoAudits(organization.getId(), AuditAction.ORGANIZATION_PROFILE_UPDATED);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT name FROM organizations WHERE id = ?",
                    String.class, organization.getId())).isEqualTo(organization.getName());
        } finally {
            cleanup(organization.getId(), null);
        }
    }

    // ---------------------------------------------------------------------
    // Organization status changes
    // ---------------------------------------------------------------------

    @Test
    void statusChangePersistsAuditRowWithPlatformAdminActor() throws Exception {
        Organization organization = pendingOrganization("audit-status");
        MockHttpSession adminSession = ReportTestFixtures.adminSession();

        performCsrfWrite(
                patch(ADMIN_PATH + "/" + organization.getId() + "/approve"),
                adminSession,
                Map.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        entityManager.flush();
        Map<String, Object> row = singleAudit(
                organization.getId(), AuditAction.ORGANIZATION_STATUS_CHANGED);
        assertThat(row.get("organization_id")).isEqualTo(organization.getId());
        assertThat(row.get("entity_type")).isEqualTo("ORGANIZATION");
        assertThat(row.get("entity_id")).isEqualTo(organization.getId());
        assertThat(row.get("actor")).isEqualTo("platform-admin");
        assertThat(row.get("detail")).isEqualTo("Organization status changed to APPROVED.");
        assertNoSecret(row, SECRET_PROFILE, SECRET_SALARY, SECRET_LEAVE);
    }

    @Test
    void invalidStatusChangeDoesNotPersistSuccessAudit() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-status-invalid");
        MockHttpSession adminSession = ReportTestFixtures.adminSession();

        performCsrfWrite(
                patch(ADMIN_PATH + "/" + organization.getId() + "/approve"),
                adminSession,
                Map.of())
                .andExpect(status().isConflict());

        assertNoAudits(organization.getId(), AuditAction.ORGANIZATION_STATUS_CHANGED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM organizations WHERE id = ?",
                String.class, organization.getId())).isEqualTo("APPROVED");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void statusChangeAuditRollsBackWithBusinessTransaction() {
        Organization organization = pendingOrganization("audit-status-rollback");
        try {
            authenticatePlatformAdmin();

            assertThatThrownBy(() -> transactionTemplate.execute(status -> {
                organizationService.updateOrganizationStatus(organization.getId(), "APPROVED");
                throw new IllegalStateException("forced rollback");
            })).isInstanceOf(IllegalStateException.class);

            assertNoAudits(organization.getId(), AuditAction.ORGANIZATION_STATUS_CHANGED);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT status FROM organizations WHERE id = ?",
                    String.class, organization.getId())).isEqualTo("PENDING");
        } finally {
            cleanup(organization.getId(), null);
        }
    }

    // ---------------------------------------------------------------------
    // Salary configuration lifecycle
    // ---------------------------------------------------------------------

    @Test
    void salaryConfigurationLifecyclePersistsAuditsWithoutSecrets() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-salary");
        Employee employee = ReportTestFixtures.employee(
                employeeRepository, organization, "AUDIT-SAL-1",
                com.salaryai.salaryaiapi.employee.EmploymentStatus.ACTIVE,
                "Engineering", "Engineer", java.time.LocalDate.of(2024, 1, 1));
        MockHttpSession session = ReportTestFixtures.session(organization);

        Map<String, Object> createPayload = new HashMap<>();
        createPayload.put("employeeId", employee.getId());
        createPayload.put("currency", "USD");
        createPayload.put("paymentFrequency", "MONTHLY");
        createPayload.put("basicSalary", "5000.00");
        createPayload.put("attendanceUnitsPerMonth", 22);
        createPayload.put("effectiveFrom", "2024-01-01");
        createPayload.put("components", List.of(Map.of(
                "type", "EARNING", "name", "Base Pay", "amount", "5000.00")));
        createPayload.put("password", SECRET_SALARY);
        createPayload.put("token", SECRET_SALARY);

        MvcResult created = performCsrfWrite(post(PAYROLL_PATH), session, createPayload)
                .andExpect(status().isOk())
                .andReturn();
        JsonNode createdNode = objectMapper.readTree(created.getResponse().getContentAsString());
        long configurationId = createdNode.get("id").asLong();
        long createdVersion = createdNode.get("version").asLong();

        Map<String, Object> updatePayload = new HashMap<>();
        updatePayload.put("version", createdVersion);
        updatePayload.put("currency", "USD");
        updatePayload.put("paymentFrequency", "MONTHLY");
        updatePayload.put("basicSalary", "5500.00");
        updatePayload.put("attendanceUnitsPerMonth", 22);
        updatePayload.put("effectiveFrom", "2024-01-01");
        updatePayload.put("effectiveTo", "2026-12-31");
        // A new component name avoids the unrelated unique-constraint ordering
        // limitation of replacing components with an unchanged name.
        updatePayload.put("components", List.of(Map.of(
                "type", "EARNING", "name", "Revised Base Pay", "amount", "5500.00")));
        updatePayload.put("password", SECRET_SALARY);

        performCsrfWrite(
                put(PAYROLL_PATH + "/" + configurationId), session, updatePayload)
                .andExpect(status().isOk());

        // The optimistic-lock version is incremented by the database flush. In
        // one test transaction the response still carries the pre-flush value,
        // so read the committed version for the next request.
        entityManager.flush();
        long versionAfterUpdate = jdbcTemplate.queryForObject(
                "SELECT version FROM salary_configurations WHERE id = ?",
                Long.class, configurationId);

        performCsrfWrite(
                post(PAYROLL_PATH + "/" + configurationId + "/deactivate"),
                session,
                Map.of("version", versionAfterUpdate))
                .andExpect(status().isOk());

        entityManager.flush();
        assertSalaryAudit(organization, configurationId,
                AuditAction.SALARY_CONFIGURATION_CREATED, "Salary configuration created.");
        assertSalaryAudit(organization, configurationId,
                AuditAction.SALARY_CONFIGURATION_UPDATED, "Salary configuration updated.");
        assertSalaryAudit(organization, configurationId,
                AuditAction.SALARY_CONFIGURATION_DEACTIVATED,
                "Salary configuration deactivated.");
    }

    @Test
    void staleSalaryConfigurationUpdateDoesNotPersistSuccessAudit() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-salary-stale");
        Employee employee = ReportTestFixtures.employee(
                employeeRepository, organization, "AUDIT-SAL-2",
                com.salaryai.salaryaiapi.employee.EmploymentStatus.ACTIVE,
                "Engineering", "Engineer", java.time.LocalDate.of(2024, 1, 1));
        SalaryConfiguration configuration = ReportTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("5000.00"));
        MockHttpSession session = ReportTestFixtures.session(organization);

        Map<String, Object> payload = new HashMap<>();
        payload.put("version", configuration.getVersion() - 1);
        payload.put("currency", "USD");
        payload.put("paymentFrequency", "MONTHLY");
        payload.put("basicSalary", "6000.00");
        payload.put("attendanceUnitsPerMonth", 22);
        payload.put("effectiveFrom", "2024-01-01");
        payload.put("components", List.of(Map.of(
                "type", "EARNING", "name", "Base Pay", "amount", "6000.00")));

        performCsrfWrite(
                put(PAYROLL_PATH + "/" + configuration.getId()), session, payload)
                .andExpect(status().isConflict());

        assertNoAudits(organization.getId(), AuditAction.SALARY_CONFIGURATION_UPDATED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT basic_salary FROM salary_configurations WHERE id = ?",
                BigDecimal.class, configuration.getId()))
                .isEqualByComparingTo("5000.00");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void salaryConfigurationAuditRollsBackWithBusinessTransaction() {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-salary-rollback");
        Employee employee = ReportTestFixtures.employee(
                employeeRepository, organization, "AUDIT-SAL-3",
                com.salaryai.salaryaiapi.employee.EmploymentStatus.ACTIVE,
                "Engineering", "Engineer", java.time.LocalDate.of(2024, 1, 1));
        try {
            authenticateOrganization(organization);

            assertThatThrownBy(() -> transactionTemplate.execute(status -> {
                salaryConfigurationService.create(
                        organization.getId(),
                        new SalaryConfigurationRequest(
                                employee.getId(),
                                "USD",
                                PaymentFrequency.MONTHLY,
                                new BigDecimal("5000.00"),
                                22,
                                java.time.LocalDate.of(2024, 1, 1),
                                null,
                                List.of(new SalaryComponentRequest(
                                        SalaryComponentType.EARNING,
                                        "Base Pay",
                                        new BigDecimal("5000.00")))));
                throw new IllegalStateException("forced rollback");
            })).isInstanceOf(IllegalStateException.class);

            assertNoAudits(organization.getId(), AuditAction.SALARY_CONFIGURATION_CREATED);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM salary_configurations WHERE organization_id = ?",
                    Integer.class, organization.getId())).isZero();
        } finally {
            cleanup(organization.getId(), employee.getId());
        }
    }

    // ---------------------------------------------------------------------
    // Leave-type updates
    // ---------------------------------------------------------------------

    @Test
    void leaveTypeUpdatePersistsAuditsWithoutSecrets() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-leave");
        MockHttpSession session = ReportTestFixtures.session(organization);

        Map<String, Object> createPayload = new HashMap<>();
        createPayload.put("name", "Annual Leave");
        createPayload.put("paid", true);
        createPayload.put("active", true);
        createPayload.put("password", SECRET_LEAVE);

        MvcResult created = performCsrfWrite(
                post(ATTENDANCE_PATH + "/leave-types"), session, createPayload)
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdNode = objectMapper.readTree(created.getResponse().getContentAsString());
        long leaveTypeId = createdNode.get("id").asLong();
        long version = createdNode.get("version").asLong();

        Map<String, Object> updatePayload = new HashMap<>();
        updatePayload.put("name", "Annual Leave");
        updatePayload.put("paid", false);
        updatePayload.put("active", true);
        updatePayload.put("version", version);
        updatePayload.put("token", SECRET_LEAVE);

        performCsrfWrite(
                put(ATTENDANCE_PATH + "/leave-types/" + leaveTypeId),
                session,
                updatePayload)
                .andExpect(status().isOk());

        entityManager.flush();
        assertLeaveTypeAudit(organization, leaveTypeId,
                AuditAction.LEAVE_TYPE_CREATED, "Leave type Annual Leave created.");
        assertLeaveTypeAudit(organization, leaveTypeId,
                AuditAction.LEAVE_TYPE_UPDATED, "Leave type Annual Leave updated.");
    }

    @Test
    void staleLeaveTypeUpdateDoesNotPersistSuccessAudit() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-leave-stale");
        LeaveType leaveType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Sick Leave", true, true));
        MockHttpSession session = ReportTestFixtures.session(organization);

        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "Must Not Persist");
        payload.put("paid", true);
        payload.put("active", true);
        payload.put("version", leaveType.getVersion() - 1);

        performCsrfWrite(
                put(ATTENDANCE_PATH + "/leave-types/" + leaveType.getId()),
                session,
                payload)
                .andExpect(status().isConflict());

        assertNoAudits(organization.getId(), AuditAction.LEAVE_TYPE_UPDATED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM leave_types WHERE id = ?",
                String.class, leaveType.getId())).isEqualTo("Sick Leave");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void leaveTypeAuditRollsBackWithBusinessTransaction() {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "audit-leave-rollback");
        try {
            String actor = organization.getEmail();
            authenticateOrganization(organization);

            assertThatThrownBy(() -> transactionTemplate.execute(status -> {
                attendanceConfigurationService.createLeaveType(
                        organization.getId(),
                        actor,
                        new LeaveTypeRequest("Annual Leave", true, true, null));
                throw new IllegalStateException("forced rollback");
            })).isInstanceOf(IllegalStateException.class);

            assertNoAudits(organization.getId(), AuditAction.LEAVE_TYPE_CREATED);
            assertThat(leaveTypeRepository.findAllByOrganizationIdOrderByNameAsc(
                    organization.getId())).isEmpty();
        } finally {
            cleanup(organization.getId(), null);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private Organization pendingOrganization(String label) {
        String unique = label + "-" + UUID.randomUUID().toString().substring(0, 8);
        Organization organization = new Organization(
                "Pending " + label,
                unique + "@example.com",
                "5550100",
                "test-hash");
        organization.setStatus("PENDING");
        return organizationRepository.saveAndFlush(organization);
    }

    private org.springframework.test.web.servlet.ResultActions performCsrfWrite(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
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

    private long profileVersion(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get(PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("version").asLong();
    }

    private void assertSalaryAudit(
            Organization organization, long configurationId,
            AuditAction action, String expectedDetail) {

        Map<String, Object> row = singleAudit(organization.getId(), action);
        assertThat(row.get("organization_id")).isEqualTo(organization.getId());
        assertThat(row.get("entity_type")).isEqualTo("SALARY_CONFIGURATION");
        assertThat(row.get("entity_id")).isEqualTo(configurationId);
        assertThat(row.get("actor")).isEqualTo(organization.getEmail());
        assertThat(row.get("detail")).isEqualTo(expectedDetail);
        assertNoSecret(row, SECRET_SALARY);
    }

    private void assertLeaveTypeAudit(
            Organization organization, long leaveTypeId,
            AuditAction action, String expectedDetail) {

        Map<String, Object> row = singleAudit(organization.getId(), action);
        assertThat(row.get("organization_id")).isEqualTo(organization.getId());
        assertThat(row.get("entity_type")).isEqualTo("LEAVE_TYPE");
        assertThat(row.get("entity_id")).isEqualTo(leaveTypeId);
        assertThat(row.get("actor")).isEqualTo(organization.getEmail());
        assertThat(row.get("detail")).isEqualTo(expectedDetail);
        assertNoSecret(row, SECRET_LEAVE);
    }

    private Map<String, Object> singleAudit(Long organizationId, AuditAction action) {
        List<Map<String, Object>> rows = auditRows(organizationId, action);
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    private void assertNoAudits(Long organizationId, AuditAction action) {
        assertThat(auditRows(organizationId, action)).isEmpty();
    }

    private List<Map<String, Object>> auditRows(Long organizationId, AuditAction action) {
        return jdbcTemplate.queryForList(
                """
                SELECT organization_id, entity_type, entity_id, action, actor, detail
                FROM attendance_audit_records
                WHERE organization_id = ? AND action = ?
                ORDER BY occurred_at, id
                """,
                organizationId,
                action.name());
    }

    private static void assertNoSecret(Map<String, Object> row, String... secrets) {
        String actor = String.valueOf(row.get("actor"));
        String detail = String.valueOf(row.get("detail"));
        for (String secret : secrets) {
            assertThat(actor).doesNotContain(secret);
            assertThat(detail).doesNotContain(secret);
        }
    }

    private static void authenticateOrganization(Organization organization) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(OrganizationLoginAuthenticationToken.authenticated(
                new OrganizationPrincipal(
                        organization.getId(), organization.getName(), organization.getEmail())));
        SecurityContextHolder.setContext(context);
    }

    private static void authenticatePlatformAdmin() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))));
        SecurityContextHolder.setContext(context);
    }

    private void cleanup(Long organizationId, Long employeeId) {
        jdbcTemplate.update(
                "DELETE FROM attendance_audit_records WHERE organization_id = ?", organizationId);
        jdbcTemplate.update(
                "DELETE FROM salary_configurations WHERE organization_id = ?", organizationId);
        jdbcTemplate.update(
                "DELETE FROM leave_types WHERE organization_id = ?", organizationId);
        jdbcTemplate.update(
                "DELETE FROM attendance_settings WHERE organization_id = ?", organizationId);
        if (employeeId != null) {
            jdbcTemplate.update("DELETE FROM employees WHERE id = ?", employeeId);
        }
        jdbcTemplate.update("DELETE FROM organizations WHERE id = ?", organizationId);
    }
}
