package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.attendance.DailyAttendanceRepository;
import com.salaryai.salaryaiapi.employee.EmployeeRepository;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.organization.OrganizationRepository;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodRequest;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class PayrollFinalizationConcurrencyTest {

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

    @Test
    void concurrentFinalizationCreatesExactlyOnePeriodAndOneRecordPerEmployee()
            throws Exception {

        Organization organization = PayrollTestFixtures.organization(
                organizationRepository, "concurrency");
        var employee = PayrollTestFixtures.employee(
                employeeRepository, organization, "PAY-CONC-1");
        PayrollTestFixtures.settings(
                attendanceSettingsRepository, organization, PayrollTestFixtures.MONTH_END);
        PayrollTestFixtures.salaryConfiguration(
                salaryConfigurationRepository, organization, employee,
                new BigDecimal("10000.00"), 22);
        PayrollTestFixtures.workingDayAttendance(
                dailyAttendanceRepository, organization, employee);

        PayrollPeriodRequest request = new PayrollPeriodRequest(
                PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<PayrollPeriodResponse>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return periodService.finalizePeriod(
                            organization.getId(), organization.getEmail(), request);
                }));
            }
            start.countDown();

            int successes = 0;
            for (Future<PayrollPeriodResponse> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                    successes++;
                } catch (Exception exception) {
                    // A losing concurrent finalization is expected to raise a conflict.
                    assertThat(exception.getCause().getClass().getSimpleName())
                            .isEqualTo("PayrollConflictException");
                }
            }
            assertThat(successes).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        assertThat(periodRepository.findByOrganizationIdAndYearAndMonth(
                organization.getId(),
                PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)).isPresent();
        long periods = periodRepository.findAll().stream()
                .filter(period -> period.getOrganization().getId().equals(organization.getId()))
                .count();
        assertThat(periods).isEqualTo(1);
        assertThat(recordRepository.findAllByOrganizationIdAndPeriodId(
                organization.getId(),
                periodRepository.findByOrganizationIdAndYearAndMonth(
                        organization.getId(),
                        PayrollTestFixtures.YEAR, PayrollTestFixtures.MONTH)
                        .orElseThrow().getId()))
                .hasSize(1);
    }
}
