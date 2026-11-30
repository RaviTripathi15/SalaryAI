package com.salaryai.salaryaiapi.attendance;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * H-05 compatibility checks for the V6 payroll audit preflight.
 *
 * <p>{@link V6MigrationCompatibilityTest} is plain JUnit: it reads the migration
 * resource from the classpath and needs no database, no Spring context and none
 * of the four required datasource environment variables. It was written but not
 * executed in this worktree.</p>
 *
 * <p>{@link V6MigrationFailureTest} is the isolated-database negative case. It
 * is disabled unless {@code -Dsalaryai.migration.failureTests=true} is supplied.
 * When enabled it uses the same guarded {@code salaryai_test} datasource and the
 * same programmatic Flyway setup as {@link AttendanceMigrationTest}: migrate to
 * V5 only, insert a payroll row whose employee belongs to a different
 * organization, then require V6 to fail with explicit counts before adding any
 * backfill column. It has not been executed locally because all four required
 * environment variables are missing.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class V6MigrationCompatibilityTest {

    @Test
    void v6MigrationSourceHasDiagnosticPreflightBeforeBackfill() throws IOException {
        AttendanceMigrationTest.assertV6PreflightSource();
    }
}

/**
 * Opt-in negative migration test. Requires the isolated PostgreSQL test database
 * and all four datasource environment variables; never points at salaryai_db.
 */
@EnabledIfSystemProperty(named = "salaryai.migration.failureTests", matches = "true")
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class V6MigrationFailureTest {

    private static final String SCHEMA =
            "v6_preflight_" + UUID.randomUUID().toString().replace("-", "");

    @Autowired
    private DataSource dataSource;

    @AfterAll
    void dropDedicatedSchema() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + SCHEMA + "\" CASCADE");
            }
        }
    }

    @Test
    void v6FailsWithCountsWhenLegacyPayrollEmployeeIsCrossTenant() throws SQLException {
        Flyway toV5 = flywayWithTarget("5");
        assertThat(toV5.migrate().migrationsExecuted).isGreaterThan(0);

        Fixture fixture = insertCrossTenantLegacyPayroll();
        assertThat(fixture.payrollOrganizationId).isNotEqualTo(fixture.employeeOrganizationId);

        Throwable failure = catchThrowable(() -> flywayWithTarget("6").migrate());
        assertThat(failure).isInstanceOf(FlywayException.class);
        assertThat(messagesOf(failure))
                .contains("V6 payroll audit preflight failed")
                .contains("0 payroll record(s) reference a missing employee")
                .contains("1 payroll record(s) reference an employee from another organization")
                .contains("1 total invalid rows")
                .contains("no payroll rows were reassigned or deleted");

        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            assertThat(countRows(connection, "payroll_records")).isEqualTo(1);
            assertThat(columnExists(connection, "payroll_records", "employee_code")).isFalse();
            assertThat(successfulV6Rows(connection)).isZero();

            // Historical tenant ownership and snapshot amounts are untouched.
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT organization_id, employee_id, total_earnings, gross_amount, net_amount "
                            + "FROM \"" + SCHEMA + "\".payroll_records WHERE id = ?")) {
                statement.setLong(1, fixture.payrollRecordId);
                try (ResultSet row = statement.executeQuery()) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getLong("organization_id"))
                            .isEqualTo(fixture.payrollOrganizationId);
                    assertThat(row.getLong("employee_id")).isEqualTo(fixture.employeeId);
                    assertThat(row.getLong("total_earnings")).isEqualTo(1000);
                    assertThat(row.getLong("gross_amount")).isEqualTo(1000);
                    assertThat(row.getLong("net_amount")).isEqualTo(1000);
                }
            }
        }
    }

    private Flyway flywayWithTarget(String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(SCHEMA)
                .target(target)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load();
    }

    /**
     * V5 permits a payroll row whose employee exists but belongs to another
     * organization: both foreign keys are satisfied, so this is a realistic
     * legacy inconsistency without disabling any constraint.
     */
    private Fixture insertCrossTenantLegacyPayroll() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            Timestamp now = new Timestamp(System.currentTimeMillis());

            long payrollOrganizationId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".organizations "
                            + "(created_at, email, name, password_hash, phone, status) "
                            + "VALUES (?, ?, ?, ?, ?, 'ACTIVE') RETURNING id",
                    now, "v6-payroll-org-" + SCHEMA + "@example.test",
                    "Payroll Org", "hash", "100");

            long employeeOrganizationId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".organizations "
                            + "(created_at, email, name, password_hash, phone, status) "
                            + "VALUES (?, ?, ?, ?, ?, 'ACTIVE') RETURNING id",
                    now, "v6-employee-org-" + SCHEMA + "@example.test",
                    "Employee Org", "hash", "200");

            long employeeId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".employees "
                            + "(organization_id, employee_code, first_name, last_name, "
                            + "work_email, joining_date, employment_status, created_at, "
                            + "updated_at, version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, 0) RETURNING id",
                    employeeOrganizationId, "V6-" + SCHEMA, "Ada", "Lovelace",
                    "ada-" + SCHEMA + "@example.test", Date.valueOf("2020-01-01"), now, now);

            long periodId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".payroll_periods "
                            + "(organization_id, year, month, status, created_by, version, "
                            + "created_at, updated_at) "
                            + "VALUES (?, 2026, 1, 'DRAFT', 'v6-migration-test', 0, ?, ?) "
                            + "RETURNING id",
                    payrollOrganizationId, now, now);

            long salaryConfigurationId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".salary_configurations "
                            + "(organization_id, employee_id, currency, payment_frequency, "
                            + "basic_salary, attendance_units_per_month, effective_from, "
                            + "active, version, created_at, updated_at) "
                            + "VALUES (?, ?, 'USD', 'MONTHLY', 1000, 22, DATE '2026-01-01', "
                            + "true, 0, ?, ?) RETURNING id",
                    employeeOrganizationId, employeeId, now, now);

            long payrollRecordId = insertId(connection,
                    "INSERT INTO \"" + SCHEMA + "\".payroll_records "
                            + "(organization_id, payroll_period_id, employee_id, status, "
                            + "currency, formula_version, salary_configuration_id, "
                            + "salary_effective_from, basic_salary, attendance_units_per_month, "
                            + "payable_units, unpaid_absence_units, total_earnings, gross_amount, "
                            + "unpaid_absence_deduction, total_deductions, net_amount, warnings, "
                            + "version, created_at, updated_at) "
                            + "VALUES (?, ?, ?, 'DRAFT', 'USD', '1.0', ?, DATE '2026-01-01', "
                            + "1000, 22, 22, 0, 1000, 1000, 0, 0, 1000, '', 0, ?, ?) "
                            + "RETURNING id",
                    payrollOrganizationId, periodId, employeeId, salaryConfigurationId, now, now);

            return new Fixture(payrollRecordId, payrollOrganizationId,
                    employeeOrganizationId, employeeId);
        }
    }

    private static long insertId(Connection connection, String sql, Object... parameters)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getLong(1);
            }
        }
    }

    private static long countRows(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM \"" + SCHEMA + "\"." + table)) {
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getLong(1);
            }
        }
    }

    private static boolean columnExists(Connection connection, String table, String column)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.columns "
                        + "WHERE table_schema = ? AND table_name = ? AND column_name = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, column);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static long successfulV6Rows(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM \"" + SCHEMA + "\".flyway_schema_history "
                        + "WHERE version = '6' AND success = true")) {
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getLong(1);
            }
        }
    }

    private static String messagesOf(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            messages.append(current.getMessage()).append('\n');
        }
        return messages.toString();
    }

    private static void assertIsolatedTestDatabase(Connection connection) throws SQLException {
        assertThat(connection.getMetaData().getURL()).endsWith("/salaryai_test");
        assertThat(connection.getMetaData().getUserName()).isEqualTo("salaryai_test_user");
    }

    private static final class Fixture {
        private final long payrollRecordId;
        private final long payrollOrganizationId;
        private final long employeeOrganizationId;
        private final long employeeId;

        private Fixture(long payrollRecordId, long payrollOrganizationId,
                        long employeeOrganizationId, long employeeId) {
            this.payrollRecordId = payrollRecordId;
            this.payrollOrganizationId = payrollOrganizationId;
            this.employeeOrganizationId = employeeOrganizationId;
            this.employeeId = employeeId;
        }
    }
}
