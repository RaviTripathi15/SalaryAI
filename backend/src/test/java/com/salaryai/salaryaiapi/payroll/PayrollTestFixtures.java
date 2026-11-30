package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AttendanceSettings;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.CalculationPolicy;
import com.salaryai.salaryaiapi.attendance.DailyAttendance;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationLoginAuthenticationToken;
import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import jakarta.servlet.http.Cookie;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared setup helpers for payroll tests. All fixtures are organization-scoped. */
final class PayrollTestFixtures {

    static final String PATH = "/api/v1/organizations/payroll";
    static final String CSRF_COOKIE = "XSRF-TOKEN";
    static final String CSRF_HEADER = "X-XSRF-TOKEN";
    static final int YEAR = 2026;
    static final int MONTH = 6;
    static final LocalDate MONTH_START = LocalDate.of(YEAR, MONTH, 1);
    static final LocalDate MONTH_END = LocalDate.of(YEAR, MONTH, 30);

    private PayrollTestFixtures() {
    }

    static Organization organization(OrganizationRepository repository, String label) {
        String unique = label + "-" + UUID.randomUUID().toString().substring(0, 8);
        Organization organization = new Organization(
                "Payroll " + label,
                unique + "@example.com",
                "5550200",
                "test-hash");
        organization.setStatus("APPROVED");
        return repository.saveAndFlush(organization);
    }

    static Employee employee(
            EmployeeRepository repository, Organization organization, String code) {

        return employee(repository, organization, code, LocalDate.of(2024, 1, 15));
    }

    static Employee employee(
            EmployeeRepository repository,
            Organization organization,
            String code,
            LocalDate joiningDate) {

        return employee(
                repository, organization, code, joiningDate, EmploymentStatus.ACTIVE, null);
    }

    static Employee employee(
            EmployeeRepository repository,
            Organization organization,
            String code,
            LocalDate joiningDate,
            EmploymentStatus status,
            LocalDateTime deactivatedAt) {

        Employee employee = new Employee(
                organization,
                code,
                "Payroll",
                "Tester",
                code.toLowerCase() + UUID.randomUUID().toString().substring(0, 8)
                        + "@example.com",
                joiningDate);
        ReflectionTestUtils.setField(employee, "employmentStatus", status);
        ReflectionTestUtils.setField(employee, "deactivatedAt", deactivatedAt);
        return repository.saveAndFlush(employee);
    }

    static AttendanceSettings settings(
            AttendanceSettingsRepository repository,
            Organization organization,
            LocalDate payrollLockThrough) {

        AttendanceSettings settings = repository.saveAndFlush(new AttendanceSettings(
                organization,
                ZoneId.of("UTC").getId(),
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI"));
        settings.update(
                settings.getTimeZoneId(),
                settings.getGracePeriodMinutes(),
                settings.getCalculationPolicy(),
                settings.getDefaultStartTime(),
                settings.getDefaultEndTime(),
                settings.getDefaultBreakMinutes(),
                settings.getDefaultWorkingDays(),
                payrollLockThrough);
        return repository.saveAndFlush(settings);
    }

    static SalaryConfiguration salaryConfiguration(
            SalaryConfigurationRepository repository,
            Organization organization,
            Employee employee,
            BigDecimal basicSalary,
            int unitsPerMonth) {

        return salaryConfiguration(
                repository, organization, employee, basicSalary, unitsPerMonth,
                LocalDate.of(2024, 1, 1), null, true);
    }

    static SalaryConfiguration salaryConfiguration(
            SalaryConfigurationRepository repository,
            Organization organization,
            Employee employee,
            BigDecimal basicSalary,
            int unitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo) {

        return salaryConfiguration(
                repository, organization, employee, basicSalary, unitsPerMonth,
                effectiveFrom, effectiveTo, true);
    }

    static SalaryConfiguration salaryConfiguration(
            SalaryConfigurationRepository repository,
            Organization organization,
            Employee employee,
            BigDecimal basicSalary,
            int unitsPerMonth,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            boolean active) {

        return repository.saveAndFlush(new SalaryConfiguration(
                organization,
                employee,
                "USD",
                PaymentFrequency.MONTHLY,
                basicSalary,
                unitsPerMonth,
                effectiveFrom,
                effectiveTo,
                active));
    }

    static void workingDayAttendance(
            DailyAttendanceRepository repository,
            Organization organization,
            Employee employee) {

        for (LocalDate date = MONTH_START; !date.isAfter(MONTH_END); date = date.plusDays(1)) {
            if (date.getDayOfWeek().getValue() <= 5) {
                daily(repository, organization, employee, date, AttendanceStatus.PRESENT);
            }
        }
    }

    static DailyAttendance daily(
            DailyAttendanceRepository repository,
            Organization organization,
            Employee employee,
            LocalDate workDate,
            AttendanceStatus status) {

        return repository.saveAndFlush(new DailyAttendance(
                organization, employee, workDate, status));
    }

    static MockHttpSession session(Organization organization) {
        OrganizationPrincipal principal = new OrganizationPrincipal(
                organization.getId(), organization.getName(), organization.getEmail());
        return session(OrganizationLoginAuthenticationToken.authenticated(principal));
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

    static String money(String value) {
        return new BigDecimal(value).setScale(2).toPlainString();
    }
}
