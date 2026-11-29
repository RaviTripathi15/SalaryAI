package com.salaryai.salaryaiapi.attendance;

import tools.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.salaryai.salaryaiapi.attendance.dto.AttendanceSettingsRequest;
import com.salaryai.salaryaiapi.attendance.dto.CorrectionRequest;
import com.salaryai.salaryaiapi.attendance.dto.HolidayRequest;
import com.salaryai.salaryaiapi.attendance.dto.LeaveDecisionRequest;
import com.salaryai.salaryaiapi.attendance.dto.LeaveRequestCreate;
import com.salaryai.salaryaiapi.attendance.dto.LeaveTypeRequest;
import com.salaryai.salaryaiapi.attendance.dto.PunchRequest;
import com.salaryai.salaryaiapi.attendance.dto.ScheduleAssignmentRequest;
import com.salaryai.salaryaiapi.attendance.dto.ScheduleRequest;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.CSRF_COOKIE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.CSRF_HEADER;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.PATH;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.WORK_DATE;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.adminSession;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.csrf;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.employee;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.organization;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.session;
import static com.salaryai.salaryaiapi.attendance.AttendanceTestFixtures.settings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class AttendanceApiSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private AttendanceEventRepository eventRepository;

    @Autowired
    private DailyAttendanceRepository dailyAttendanceRepository;

    private Organization organization;
    private Organization otherOrganization;
    private Employee employee;
    private Employee foreignEmployee;
    private AttendanceSettings settings;
    private MockHttpSession session;
    private MockHttpSession otherSession;

    @BeforeEach
    void setUp() {
        organization = organization(organizationRepository, "api-security");
        otherOrganization = organization(organizationRepository, "api-security-other");
        employee = employee(employeeRepository, organization, "API-1");
        foreignEmployee = employee(employeeRepository, otherOrganization, "API-FOREIGN");
        settings = settings(settingsRepository, organization);
        session = session(organization);
        otherSession = session(otherOrganization);
    }

    @AfterEach
    void tearDown() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void unauthenticatedAndPlatformAdminSessionsAreDenied() throws Exception {
        mockMvc.perform(get(PATH + "/settings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value(
                        "Your organization session is not active. Please sign in again."));
        mockMvc.perform(get(PATH + "/daily").session(adminSession()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(
                        "This account is not authorized for the organization workspace."));
        mockMvc.perform(get(PATH + "/events").session(otherSession))
                .andExpect(status().isOk());
    }

    @Test
    void stateChangingAttendanceEndpointsRequireCsrf() throws Exception {
        mockMvc.perform(post(PATH + "/punches/check-in")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new PunchRequest(
                                employee.getId(), "no-csrf", Instant.parse("2026-06-15T09:00:00Z")))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put(PATH + "/settings")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(settingsRequest(settings.getVersion()))))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete(PATH + "/schedules/1").session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    void punchEndpointsUseAuthenticatedTenantAndRejectForeignEmployee() throws Exception {
        AttendanceTestFixtures.CsrfTokens foreignTokens = csrf(mockMvc);
        mockMvc.perform(post(PATH + "/punches/check-in")
                        .session(session)
                        .cookie(foreignTokens.cookie())
                        .header(CSRF_HEADER, foreignTokens.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new PunchRequest(
                                foreignEmployee.getId(), "foreign-punch",
                                Instant.parse("2026-06-15T09:00:00Z")))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Attendance record not found."));
        assertThat(eventRepository.count()).isZero();

        MvcResult checkIn = performPost(PATH + "/punches/check-in", new PunchRequest(
                employee.getId(), "api-in", Instant.parse("2026-06-15T09:00:00Z")), session);
        assertThat(checkIn.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(checkIn, "$.duplicateRequest")).isEqualTo(false);
        assertThat(json(checkIn, "$.workDate")).isEqualTo(WORK_DATE.toString());

        MvcResult replay = performPost(PATH + "/punches/check-in", new PunchRequest(
                employee.getId(), "api-in", Instant.parse("2026-06-15T12:00:00Z")), session);
        assertThat(json(replay, "$.duplicateRequest")).isEqualTo(true);
        assertThat(json(replay, "$.eventId")).isEqualTo(json(checkIn, "$.eventId"));

        MvcResult checkOut = performPost(PATH + "/punches/check-out", new PunchRequest(
                employee.getId(), "api-out", Instant.parse("2026-06-15T17:00:00Z")), session);
        assertThat(checkOut.getResponse().getStatus()).isEqualTo(200);

        mockMvc.perform(get(PATH + "/events")
                        .param("employeeId", employee.getId().toString())
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(PATH + "/events")
                        .param("employeeId", employee.getId().toString())
                        .session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(PATH + "/daily/" + employee.getId() + "/" + WORK_DATE)
                        .session(otherSession))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PATH + "/daily/" + employee.getId() + "/" + WORK_DATE)
                        .session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PRESENT"))
                .andExpect(jsonPath("$.workedMinutes").value(420));
    }

    @Test
    void settingsEndpointPersistsTenantSettingsAndRejectsStaleVersion() throws Exception {
        mockMvc.perform(get(PATH + "/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZoneId").value("UTC"))
                .andExpect(jsonPath("$.version").value(settings.getVersion()));

        long originalVersion = settings.getVersion();
        MvcResult updated = performPut(PATH + "/settings",
                settingsRequest(originalVersion), session);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(updated, "$.timeZoneId")).isEqualTo("Asia/Kolkata");
        assertThat(json(updated, "$.gracePeriodMinutes")).isEqualTo(10);
        assertThat(json(updated, "$.version", Long.class)).isGreaterThan(originalVersion);

        AttendanceTestFixtures.CsrfTokens staleTokens = csrf(mockMvc);
        mockMvc.perform(put(PATH + "/settings")
                        .session(session)
                        .cookie(staleTokens.cookie())
                        .header(CSRF_HEADER, staleTokens.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(settingsRequest(originalVersion))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(
                        "The attendance record changed. Reload it and try again."));
    }

    @Test
    void configurationLeaveHolidayAndCorrectionApisRoundTripWithinTenant() throws Exception {
        MvcResult scheduleResult = performPost(PATH + "/schedules", new ScheduleRequest(
                "api-shift", LocalTime.of(8, 0), LocalTime.of(16, 0), 30,
                "MON,TUE,WED,THU,FRI", LocalDate.of(2024, 1, 1), null, true, false, null),
                session);
        assertThat(scheduleResult.getResponse().getStatus()).isEqualTo(201);
        Long scheduleId = json(scheduleResult, "$.id", Long.class);

        MvcResult assignmentResult = performPost(PATH + "/assignments",
                new ScheduleAssignmentRequest(
                        employee.getId(), scheduleId, LocalDate.of(2024, 1, 1), null, null),
                session);
        assertThat(assignmentResult.getResponse().getStatus()).isEqualTo(201);

        MvcResult leaveTypeResult = performPost(PATH + "/leave-types",
                new LeaveTypeRequest("API Leave", true, true, null), session);
        assertThat(leaveTypeResult.getResponse().getStatus()).isEqualTo(201);
        Long leaveTypeId = json(leaveTypeResult, "$.id", Long.class);

        MvcResult leaveResult = performPost(PATH + "/leave-requests",
                new LeaveRequestCreate(
                        employee.getId(), leaveTypeId, WORK_DATE.plusDays(10),
                        WORK_DATE.plusDays(11), "Family event"),
                session);
        assertThat(leaveResult.getResponse().getStatus()).isEqualTo(201);
        Long leaveId = json(leaveResult, "$.id", Long.class);
        long leaveVersion = json(leaveResult, "$.version", Long.class);

        MvcResult approvedLeave = performPost(
                PATH + "/leave-requests/" + leaveId + "/approve",
                new LeaveDecisionRequest(leaveVersion), session);
        assertThat(approvedLeave.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(approvedLeave, "$.status")).isEqualTo("APPROVED");

        MvcResult holidayResult = performPost(PATH + "/holidays", new HolidayRequest(
                "API Holiday", WORK_DATE.plusDays(20), "Company holiday", "default", null),
                session);
        assertThat(holidayResult.getResponse().getStatus()).isEqualTo(201);

        performPost(PATH + "/punches/check-in", new PunchRequest(
                employee.getId(), "correction-in", Instant.parse("2026-06-15T09:10:00Z")), session);
        performPost(PATH + "/punches/check-out", new PunchRequest(
                employee.getId(), "correction-out", Instant.parse("2026-06-15T17:00:00Z")), session);
        DailyAttendance daily = dailyAttendanceRepository
                .findByOrganizationIdAndEmployeeIdAndWorkDate(
                        organization.getId(), employee.getId(), WORK_DATE)
                .orElseThrow();

        MvcResult correctionResult = performPost(PATH + "/corrections", new CorrectionRequest(
                daily.getId(), "Clock drift", AttendanceStatus.PRESENT,
                Instant.parse("2026-06-15T09:00:00Z"), null, daily.getVersion()), session);
        assertThat(correctionResult.getResponse().getStatus()).isEqualTo(201);
        assertThat(json(correctionResult, "$.reason")).isEqualTo("Clock drift");

        mockMvc.perform(get(PATH + "/schedules").session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").doesNotExist());
        mockMvc.perform(get(PATH + "/leave-types").session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").doesNotExist());
        mockMvc.perform(get(PATH + "/leave-requests").session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(PATH + "/holidays").session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(PATH + "/corrections").session(otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(PATH + "/leave-requests/" + leaveId).session(otherSession))
                .andExpect(status().isNotFound());
        AttendanceTestFixtures.CsrfTokens foreignWriteTokens = csrf(mockMvc);
        mockMvc.perform(put(PATH + "/leave-types/" + leaveTypeId)
                        .session(otherSession)
                        .cookie(foreignWriteTokens.cookie())
                        .header(CSRF_HEADER, foreignWriteTokens.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LeaveTypeRequest("Stolen", true, true, 0L))))
                .andExpect(status().isNotFound());
    }

    private AttendanceSettingsRequest settingsRequest(long version) {
        return new AttendanceSettingsRequest(
                "Asia/Kolkata", 10, CalculationPolicy.STANDARD,
                LocalTime.of(9, 0), LocalTime.of(17, 0), 60,
                "MON,TUE,WED,THU,FRI", null, version);
    }

    private MvcResult performPost(String path, Object body, MockHttpSession targetSession)
            throws Exception {

        AttendanceTestFixtures.CsrfTokens tokens = csrf(mockMvc);
        return mockMvc.perform(post(path)
                        .session(targetSession)
                        .cookie(tokens.cookie())
                        .header(CSRF_HEADER, tokens.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andReturn();
    }

    private MvcResult performPut(String path, Object body, MockHttpSession targetSession)
            throws Exception {

        AttendanceTestFixtures.CsrfTokens tokens = csrf(mockMvc);
        return mockMvc.perform(put(path)
                        .session(targetSession)
                        .cookie(tokens.cookie())
                        .header(CSRF_HEADER, tokens.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andReturn();
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private Object json(MvcResult result, String expression) throws Exception {
        return json(result, expression, Object.class);
    }

    private <T> T json(MvcResult result, String expression, Class<T> type) throws Exception {
        Object value = JsonPath.read(result.getResponse().getContentAsString(), expression);
        if (type == Long.class && value instanceof Number number) {
            return type.cast(number.longValue());
        }
        return type.cast(value);
    }
}
