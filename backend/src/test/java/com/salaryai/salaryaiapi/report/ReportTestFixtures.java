package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.attendance.AttendanceSettings;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.AttendanceStatus;
import com.salaryai.salaryaiapi.attendance.CalculationPolicy;
import com.salaryai.salaryaiapi.attendance.DailyAttendance;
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
import com.salaryai.salaryaiapi.employee.EmploymentStatus;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationLoginAuthenticationToken;
import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.PaymentFrequency;
import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodRepository;
import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollRecordRepository;
import com.salaryai.salaryaiapi.payroll.PayrollSnapshotLine;
import com.salaryai.salaryaiapi.payroll.PayrollStatus;
import com.salaryai.salaryaiapi.payroll.SalaryComponentType;
import com.salaryai.salaryaiapi.payroll.SalaryConfiguration;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationRepository;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Organization-scoped fixtures for reporting integration tests. */
public final class ReportTestFixtures {

    public static final String PATH = "/api/v1/organizations/reports";
    public static final String PROFILE_PATH = "/api/v1/organizations/profile";
    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";
    public static final int YEAR = 2026;
    public static final int MONTH = 6;

    private ReportTestFixtures() {
    }

    public static Organization organization(OrganizationRepository repository, String label) {
        String unique = label + "-" + UUID.randomUUID().toString().substring(0, 8);
        Organization organization = new Organization(
                "Report " + label,
                unique + "@example.com",
                "5550100",
                "test-hash");
        organization.setStatus("APPROVED");
        return repository.saveAndFlush(organization);
    }

    public static Employee employee(
            EmployeeRepository repository,
            Organization organization,
            String code,
            EmploymentStatus status,
            String department,
            String designation,
            LocalDate joiningDate) {

        Employee employee = new Employee(
                organization,
                code,
                "Report",
                "Tester " + code,
                code.toLowerCase() + UUID.randomUUID().toString().substring(0, 8)
                        + "@example.com",
                joiningDate);
        employee.setDepartment(department);
        employee.setDesignation(designation);
        if (status == EmploymentStatus.INACTIVE) {
            employee.deactivate();
        }
        return repository.saveAndFlush(employee);
    }

    public static AttendanceSettings settings(
            AttendanceSettingsRepository repository, Organization organization) {

        return repository.saveAndFlush(new AttendanceSettings(
                organization,
                ZoneId.of("UTC").getId(),
                0,
                CalculationPolicy.STRICT,
                LocalTime.of(9, 0),
                LocalTime.of(17, 0),
                60,
                "MON,TUE,WED,THU,FRI"));
    }

    public static Holiday holiday(
            HolidayRepository repository,
            Organization organization,
            String name,
            LocalDate holidayDate) {

        return repository.saveAndFlush(new Holiday(
                organization, name, holidayDate, "fixture", "default"));
    }

    public static LeaveRequest approvedLeave(
            LeaveTypeRepository leaveTypeRepository,
            LeaveRequestRepository leaveRequestRepository,
            Organization organization,
            Employee employee,
            LocalDate fromDate,
            LocalDate toDate) {

        LeaveType leaveType = leaveTypeRepository.saveAndFlush(
                new LeaveType(organization, "Fixture Leave " + UUID.randomUUID(), true, true));
        LeaveRequest request = new LeaveRequest(
                organization, employee, leaveType, fromDate, toDate, "fixture");
        request.decide(LeaveStatus.APPROVED, "fixture@example.com");
        return leaveRequestRepository.saveAndFlush(request);
    }

    public static DailyAttendance daily(
            DailyAttendanceRepository repository,
            Organization organization,
            Employee employee,
            LocalDate workDate,
            AttendanceStatus status,
            int workedMinutes,
            int lateMinutes,
            int breakMinutes) {

        DailyAttendance record = new DailyAttendance(
                organization, employee, workDate, status);
        record.applyCalculation(
                status, null, null, null, null,
                workedMinutes, lateMinutes, breakMinutes);
        record.captureCalculationSnapshot(
                "UTC", 0, CalculationPolicy.STRICT, 60, "default",
                "MON,TUE,WED,THU,FRI", LocalTime.of(9, 0), LocalTime.of(17, 0), false);
        return repository.saveAndFlush(record);
    }

    public static SalaryConfiguration salaryConfiguration(
            SalaryConfigurationRepository repository,
            Organization organization,
            Employee employee,
            BigDecimal basicSalary) {

        return repository.saveAndFlush(new SalaryConfiguration(
                organization,
                employee,
                "USD",
                PaymentFrequency.MONTHLY,
                basicSalary,
                22,
                LocalDate.of(2024, 1, 1),
                null,
                true));
    }

    public static PayrollPeriod period(
            PayrollPeriodRepository repository,
            Organization organization,
            int year,
            int month,
            PayrollStatus status) {

        PayrollPeriod period = new PayrollPeriod(
                organization, year, month, "fixture@example.com");
        if (status == PayrollStatus.FINALIZED) {
            period.markFinalized("fixture@example.com", Instant.now());
        } else if (status == PayrollStatus.PAID) {
            period.markFinalized("fixture@example.com", Instant.now());
            period.markPaid("fixture@example.com", Instant.now());
        }
        return repository.saveAndFlush(period);
    }

    public static PayrollRecord payrollRecord(
            PayrollRecordRepository repository,
            Organization organization,
            PayrollPeriod period,
            Employee employee,
            SalaryConfiguration configuration,
            PayrollStatus status,
            BigDecimal gross,
            BigDecimal deductions,
            BigDecimal earning,
            BigDecimal deduction) {

        String employeeName = employee.getFirstName() + " " + employee.getLastName();
        PayrollRecord record = new PayrollRecord(
                organization,
                period,
                employee,
                employee.getEmployeeCode(),
                employeeName,
                status,
                "USD",
                "2.0",
                configuration.getId(),
                LocalDate.of(2024, 1, 1),
                null,
                null,
                new BigDecimal("10000.00"),
                22,
                new BigDecimal("22.00"),
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2),
                gross,
                gross,
                deductions,
                deductions,
                gross.subtract(deductions),
                "");
        record.addSnapshotLine(new PayrollSnapshotLine(
                organization, SalaryComponentType.EARNING, "Base Pay", earning));
        record.addSnapshotLine(new PayrollSnapshotLine(
                organization, SalaryComponentType.DEDUCTION, "Tax", deduction));
        return repository.saveAndFlush(record);
    }

    public static MockHttpSession session(Organization organization) {
        OrganizationPrincipal principal = new OrganizationPrincipal(
                organization.getId(), organization.getName(), organization.getEmail());
        return session(OrganizationLoginAuthenticationToken.authenticated(principal));
    }

    public static MockHttpSession adminSession() {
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

    public record CsrfTokens(Cookie cookie, String token) {
    }

    public static CsrfTokens csrf(MockMvc mockMvc) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie(CSRF_COOKIE);
        assertThat(cookie).isNotNull();
        return new CsrfTokens(cookie, cookie.getValue());
    }

    public static String money(String value) {
        return new BigDecimal(value).setScale(2).toPlainString();
    }
}
