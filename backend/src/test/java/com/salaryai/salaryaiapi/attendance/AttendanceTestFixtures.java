package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationLoginAuthenticationToken;
import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import jakarta.servlet.http.Cookie;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared setup helpers for attendance tests. All fixtures are organization-scoped. */
final class AttendanceTestFixtures {

    static final String PATH = "/api/v1/organizations/attendance";
    static final String CSRF_COOKIE = "XSRF-TOKEN";
    static final String CSRF_HEADER = "X-XSRF-TOKEN";
    static final LocalDate WORK_DATE = LocalDate.of(2026, 6, 15);

    private AttendanceTestFixtures() {
    }

    static Organization organization(OrganizationRepository repository, String label) {
        String unique = label + "-" + UUID.randomUUID().toString().substring(0, 8);
        Organization organization = new Organization(
                "Attendance " + label,
                unique + "@example.com",
                "5550100",
                "test-hash");
        organization.setStatus("APPROVED");
        return repository.saveAndFlush(organization);
    }

    static Employee employee(
            EmployeeRepository repository, Organization organization, String code) {
        return employee(repository, organization, code, code + "@example.com");
    }

    static Employee employee(
            EmployeeRepository repository,
            Organization organization,
            String code,
            String email) {

        Employee employee = new Employee(
                organization,
                code,
                "Attendance",
                "Tester",
                email + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com",
                LocalDate.of(2024, 1, 15));
        return repository.saveAndFlush(employee);
    }

    static AttendanceSettings settings(
            AttendanceSettingsRepository repository, Organization organization) {
        return settings(repository, organization, ZoneId.of("UTC"));
    }

    static AttendanceSettings settings(
            AttendanceSettingsRepository repository,
            Organization organization,
            ZoneId zone) {

        return repository.saveAndFlush(new AttendanceSettings(
                organization,
                zone.getId(),
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI"));
    }

    static AttendanceSchedule schedule(
            AttendanceScheduleRepository repository,
            Organization organization,
            String name,
            LocalTime start,
            LocalTime end,
            boolean overnight) {

        return repository.saveAndFlush(new AttendanceSchedule(
                organization,
                name + "-" + UUID.randomUUID().toString().substring(0, 8),
                start,
                end,
                30,
                "MON,TUE,WED,THU,FRI,SAT,SUN",
                LocalDate.of(2024, 1, 1),
                null,
                true,
                overnight));
    }

    static EmployeeScheduleAssignment assignment(
            EmployeeScheduleAssignmentRepository repository,
            Organization organization,
            Employee employee,
            AttendanceSchedule schedule,
            LocalDate from,
            LocalDate to) {

        return repository.saveAndFlush(new EmployeeScheduleAssignment(
                organization, employee, schedule, from, to));
    }

    static LeaveType leaveType(
            LeaveTypeRepository repository, Organization organization, String name) {
        return repository.saveAndFlush(new LeaveType(
                organization, name + "-" + UUID.randomUUID().toString().substring(0, 8),
                true, true));
    }

    static Holiday holiday(
            HolidayRepository repository, Organization organization, LocalDate date) {
        return repository.saveAndFlush(new Holiday(
                organization, "Holiday " + date, date, "Company holiday", "default"));
    }

    static LeaveRequest leaveRequest(
            LeaveRequestRepository repository,
            Organization organization,
            Employee employee,
            LeaveType leaveType,
            LocalDate from,
            LocalDate to,
            LeaveStatus status) {

        LeaveRequest request = new LeaveRequest(
                organization, employee, leaveType, from, to, "Family event");
        if (status != LeaveStatus.PENDING) {
            request.decide(status, "admin@example.com");
        }
        return repository.saveAndFlush(request);
    }

    static MockHttpSession session(Organization organization) {
        OrganizationPrincipal principal = new OrganizationPrincipal(
                organization.getId(), organization.getName(), organization.getEmail());
        return session(
                OrganizationLoginAuthenticationToken.authenticated(principal));
    }

    static MockHttpSession adminSession() {
        return session(UsernamePasswordAuthenticationToken.authenticated(
                "admin@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))));
    }

    private static MockHttpSession session(Authentication authentication) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context);
        return session;
    }

    record CsrfTokens(Cookie cookie, String token) {
    }

    static CsrfTokens csrf(MockMvc mockMvc) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie(CSRF_COOKIE);
        assertThat(cookie).isNotNull();
        return new CsrfTokens(cookie, cookie.getValue());
    }
}
