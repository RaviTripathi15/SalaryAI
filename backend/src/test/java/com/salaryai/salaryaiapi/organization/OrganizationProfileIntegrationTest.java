package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.report.ReportTestFixtures;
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

import java.util.Locale;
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
class OrganizationProfileIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AttendanceSettingsRepository attendanceSettingsRepository;

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void loadProfileReturnsSafeFieldsIncludingVersion() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-load");
        MockHttpSession session = ReportTestFixtures.session(organization);

        MvcResult result = mockMvc.perform(
                        get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(organization.getName()))
                .andExpect(jsonPath("$.email").value(organization.getEmail()))
                .andExpect(jsonPath("$.phone").value(organization.getPhone()))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.version").isNumber())
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("version").asLong()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    void successfulUpdateUsesVersionAndIncrementsIt() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-update");
        MockHttpSession session = ReportTestFixtures.session(organization);
        long version = currentVersion(session);

        MvcResult updated = performUpdate(
                session, version, "Renamed Org",
                "renamed-profile@example.com", "5551234")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Org"))
                .andExpect(jsonPath("$.email").value("renamed-profile@example.com"))
                .andExpect(jsonPath("$.phone").value("5551234"))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.version").value(version + 1))
                .andReturn();

        assertThat(objectMapper.readTree(
                updated.getResponse().getContentAsString()).get("version").asLong())
                .isEqualTo(version + 1);
        mockMvc.perform(get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Org"));
    }

    @Test
    void staleVersionIsRejected() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-stale");
        MockHttpSession session = ReportTestFixtures.session(organization);
        long version = currentVersion(session);

        performUpdate(session, version - 1, "Stale Org",
                "stale-profile@example.com", "5551234")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value("Organization profile changed. Reload it and try again."));

        mockMvc.perform(get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(organization.getName()));
    }

    @Test
    void invalidEmailIsRejected() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-email");
        MockHttpSession session = ReportTestFixtures.session(organization);

        performUpdate(session, currentVersion(session), "Bad Email",
                "not-an-email", "5551234")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid organization profile."));
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-duplicate");
        Organization other = ReportTestFixtures.organization(
                organizationRepository, "profile-other");
        MockHttpSession session = ReportTestFixtures.session(organization);

        performUpdate(session, currentVersion(session), "Duplicate Email",
                other.getEmail().toUpperCase(Locale.ROOT), "5551234")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error")
                        .value("Organization profile conflicts with an existing record."));
    }

    @Test
    void statusCannotBeChangedThroughProfileUpdate() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-status");
        MockHttpSession session = ReportTestFixtures.session(organization);
        var csrf = ReportTestFixtures.csrf(mockMvc);

        mockMvc.perform(put(ReportTestFixtures.PROFILE_PATH)
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Still Approved",
                                "email", "approved-profile@example.com",
                                "phone", "5550000",
                                "version", currentVersion(session),
                                "status", "REJECTED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void settingsViewIsReadOnlyAndReflectsAttendanceConfiguration() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-settings");
        ReportTestFixtures.settings(attendanceSettingsRepository, organization);
        MockHttpSession session = ReportTestFixtures.session(organization);

        mockMvc.perform(get("/api/v1/organizations/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendanceTimeZoneId").value("UTC"))
                .andExpect(jsonPath("$.attendanceCalculationPolicy").value("STRICT"))
                .andExpect(jsonPath("$.organizationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.profile.email").value(organization.getEmail()))
                .andExpect(jsonPath("$.payrollLockThrough").value(org.hamcrest.Matchers.nullValue()));

        var csrf = ReportTestFixtures.csrf(mockMvc);
        mockMvc.perform(put("/api/v1/organizations/settings")
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attendanceTimeZoneId", "Pacific/Kiritimati"))))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(get("/api/v1/organizations/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendanceTimeZoneId").value("UTC"));
    }

    @Test
    void requiredProfileFieldsUseExactAllowlistedMessages() throws Exception {
        Organization organization = ReportTestFixtures.organization(
                organizationRepository, "profile-required");
        MockHttpSession session = ReportTestFixtures.session(organization);
        long version = currentVersion(session);

        assertProfileValidationMessage(session, Map.of(
                "email", "required-fields@example.com",
                "phone", "5551234",
                "version", version), "Organization name is required.");
        assertProfileValidationMessage(session, Map.of(
                "name", "Required Fields",
                "phone", "5551234",
                "version", version), "Organization email is required.");
        assertProfileValidationMessage(session, Map.of(
                "name", "Required Fields",
                "email", "required-fields@example.com",
                "version", version), "Organization phone is required.");
        assertProfileValidationMessage(session, Map.of(
                "name", "Required Fields",
                "email", "required-fields@example.com",
                "phone", "5551234"), "Version is required.");
    }

    private void assertProfileValidationMessage(
            MockHttpSession session, Map<String, Object> payload, String message)
            throws Exception {

        var csrf = ReportTestFixtures.csrf(mockMvc);
        mockMvc.perform(put(ReportTestFixtures.PROFILE_PATH)
                        .session(session)
                        .cookie(csrf.cookie())
                        .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(message));
    }

    private long currentVersion(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(
                        get(ReportTestFixtures.PROFILE_PATH).session(session))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("version").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions performUpdate(
            MockHttpSession session,
            long version,
            String name,
            String email,
            String phone) throws Exception {

        var csrf = ReportTestFixtures.csrf(mockMvc);
        return mockMvc.perform(put(ReportTestFixtures.PROFILE_PATH)
                .session(session)
                .cookie(csrf.cookie())
                .header(ReportTestFixtures.CSRF_HEADER, csrf.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", name,
                        "email", email,
                        "phone", phone,
                        "version", version))));
    }
}
