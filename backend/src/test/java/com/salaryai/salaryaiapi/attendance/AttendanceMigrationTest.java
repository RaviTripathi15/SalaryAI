package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.admin.PlatformAdmin;
import com.salaryai.salaryaiapi.admin.PlatformAdminBootstrapState;
import com.salaryai.salaryaiapi.employee.Employee;
import com.salaryai.salaryaiapi.organization.Organization;
import com.salaryai.salaryaiapi.payroll.PayrollPeriod;
import com.salaryai.salaryaiapi.payroll.PayrollRecord;
import com.salaryai.salaryaiapi.payroll.PayrollRecordSegment;
import com.salaryai.salaryaiapi.payroll.PayrollSnapshotLine;
import com.salaryai.salaryaiapi.payroll.SalaryComponent;
import com.salaryai.salaryaiapi.payroll.SalaryConfiguration;
import org.flywaydb.core.Flyway;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.tool.schema.spi.DelayedDropRegistryNotAvailableImpl;
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the Flyway chain and Hibernate entity mapping inside a dedicated
 * schema in the isolated salaryai_test database. Flyway runs programmatically
 * through the existing DataSource bean, so the strict datasource guards remain
 * untouched and the development database is never contacted.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AttendanceMigrationTest {

    private static final String SCHEMA =
            "attendance_mig_" + UUID.randomUUID().toString().replace("-", "");
    private static final String LEGACY_SCHEMA = SCHEMA + "_legacy";
    private static final String ORDER_SCHEMA = SCHEMA + "_order";

    @Autowired
    private DataSource dataSource;

    @AfterAll
    void dropDedicatedSchema() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + SCHEMA + "\" CASCADE");
                statement.execute("DROP SCHEMA IF EXISTS \"" + LEGACY_SCHEMA + "\" CASCADE");
                statement.execute("DROP SCHEMA IF EXISTS \"" + ORDER_SCHEMA + "\" CASCADE");
            }
        }
    }

    @Test
    void migrationsApplyInDedicatedSchemaAndHibernateMappingIsValid()
            throws IOException, SQLException {

        // H-05: inspect the migration source before Flyway runs. Flyway executes
        // classpath:db/migration into this class's random dedicated schema, so
        // the SQL text is available without a second database connection. The
        // no-Spring/no-database runner for these same checks is
        // V6MigrationCompatibilityTest.
        assertV6PreflightSource();

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(SCHEMA)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(8);

        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            assertMigratedSchema(connection);
        }

        validateHibernateMapping(SCHEMA);
    }

    @Test
    void hibernateValidationFailsBeforeMigrationsAndSucceedsAfterwards()
            throws SQLException {

        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA IF NOT EXISTS \"" + ORDER_SCHEMA + "\"");
            }
        }

        assertThatThrownBy(() -> validateHibernateMapping(ORDER_SCHEMA))
                .isInstanceOf(RuntimeException.class);

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(ORDER_SCHEMA)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(8);
        validateHibernateMapping(ORDER_SCHEMA);
    }

    @Test
    void invalidLegacyBootstrapStateCausesFlywayToFailClosed() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertIsolatedTestDatabase(connection);
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA IF NOT EXISTS \"" + LEGACY_SCHEMA + "\"");
                statement.execute("CREATE TABLE \"" + LEGACY_SCHEMA
                        + "\".platform_admin_bootstrap_state (singleton boolean)");
            }
        }

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(LEGACY_SCHEMA)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load();

        assertThatThrownBy(flyway::migrate).isInstanceOf(RuntimeException.class);
    }

    /**
     * H-05 source-level guard for the V6 preflight. It verifies ordering and
     * intent only; runtime proof with inconsistent legacy rows is deferred to
     * the opt-in isolated-database test in V6MigrationCompatibilityTest.
     */
    static void assertV6PreflightSource() throws IOException {
        String sql;
        try (InputStream resource = AttendanceMigrationTest.class
                .getResourceAsStream("/db/migration/V6__payroll_audit.sql")) {
            assertThat(resource).as("V6 migration resource").isNotNull();
            sql = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        String compact = sql.replaceAll("\\s+", " ");

        int preflight = compact.indexOf("DO $$");
        int backfill = compact.indexOf("UPDATE payroll_records r");
        int notNull = compact.indexOf("ALTER COLUMN employee_code SET NOT NULL");
        assertThat(preflight).as("preflight DO block").isGreaterThanOrEqualTo(0);
        assertThat(backfill).as("tenant-matched backfill").isGreaterThan(preflight);
        assertThat(notNull).as("NOT NULL transition").isGreaterThan(backfill);

        assertThat(compact).contains(
                "LEFT JOIN employees e ON e.id = r.employee_id",
                "count(*) FILTER (WHERE e.id IS NULL)",
                "e.organization_id IS DISTINCT FROM r.organization_id",
                "RAISE EXCEPTION",
                "V6 payroll audit preflight failed",
                "no payroll rows were reassigned or deleted");

        // Existing V6 backfill, constraints and segment table are preserved.
        assertThat(compact).contains(
                "e.id = r.employee_id",
                "e.organization_id = r.organization_id",
                "fk_payroll_record_salary_configuration",
                "ck_payroll_record_net_amount",
                "payroll_record_segments");
        assertThat(compact).doesNotContain(
                "DELETE FROM payroll_records",
                "UPDATE employees",
                "SET net_amount",
                "SET basic_salary",
                "SET payable_units");
    }

    private void assertMigratedSchema(Connection connection) throws SQLException {
        Set<String> tables = new HashSet<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = ?")) {
            statement.setString(1, SCHEMA);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    tables.add(rows.getString(1));
                }
            }
        }

        assertThat(tables).contains(
                "organizations",
                "platform_admins",
                "employees",
                "attendance_settings",
                "attendance_schedules",
                "employee_schedule_assignments",
                "attendance_events",
                "daily_attendance",
                "leave_types",
                "leave_requests",
                "holidays",
                "attendance_corrections",
                "attendance_audit_records",
                "salary_configurations",
                "salary_components",
                "payroll_periods",
                "payroll_records",
                "payroll_snapshot_lines",
                "payroll_record_segments",
                "platform_admin_bootstrap_state",
                "platform_admin_login_attempts",
                "flyway_schema_history");
        assertThat(tables).noneMatch(table -> table.toLowerCase().contains("month"));

        List<String> versions = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT version, success FROM \"" + SCHEMA + "\".flyway_schema_history "
                        + "ORDER BY installed_rank")) {
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    assertThat(rows.getBoolean("success")).isTrue();
                    String version = rows.getString("version");
                    if (version != null) {
                        versions.add(version);
                    }
                }
            }
        }
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8");

        assertV8BootstrapState(connection);
        assertV8LimiterSchema(connection);

        Map<String, String> columnTypes = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT table_name, column_name, data_type "
                        + "FROM information_schema.columns WHERE table_schema = ?")) {
            statement.setString(1, SCHEMA);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    columnTypes.put(rows.getString(1) + "." + rows.getString(2),
                            rows.getString(3));
                }
            }
        }
        assertThat(columnTypes).containsEntry(
                "attendance_events.occurred_at", "timestamp with time zone");
        assertThat(columnTypes).containsEntry(
                "daily_attendance.first_check_in", "timestamp with time zone");
        assertThat(columnTypes).containsEntry(
                "attendance_corrections.corrected_at", "timestamp with time zone");
        assertThat(columnTypes).containsEntry(
                "attendance_audit_records.occurred_at", "timestamp with time zone");
        assertThat(columnTypes).containsEntry(
                "daily_attendance.calculation_time_zone_id", "character varying");
        assertThat(columnTypes).containsEntry(
                "daily_attendance.calculation_break_minutes", "integer");
        assertThat(columnTypes).containsEntry(
                "attendance_corrections.corrected_worked_minutes", "integer");
        assertThat(columnTypes).containsEntry(
                "salary_configurations.basic_salary", "numeric");
        assertThat(columnTypes).containsEntry(
                "payroll_records.payable_units", "numeric");
        assertThat(columnTypes).containsEntry(
                "payroll_periods.finalized_at", "timestamp with time zone");
        assertThat(columnTypes).containsEntry("payroll_records.employee_code", "character varying");
        assertThat(columnTypes).containsEntry("payroll_records.employee_name", "character varying");
        assertThat(columnTypes).containsEntry("payroll_records.paid_leave_units", "numeric");
        assertThat(columnTypes).containsEntry("payroll_records.unpaid_leave_units", "numeric");
        assertThat(columnTypes).containsEntry(
                "payroll_record_segments.chargeable_units", "numeric");
        assertThat(columnTypes).containsEntry(
                "payroll_record_segments.salary_configuration_version", "bigint");
        assertNumericColumn(connection, "salary_configurations", "basic_salary", 19, 2);
        assertNumericColumn(connection, "payroll_records", "net_amount", 19, 2);
        assertNumericColumn(connection, "payroll_records", "paid_leave_units", 7, 2);
        assertNumericColumn(connection, "payroll_records", "unpaid_leave_units", 7, 2);
        assertNumericColumn(connection, "payroll_record_segments", "chargeable_units", 7, 2);
        assertColumnNotNull(connection, "payroll_records", "employee_code");
        assertColumnNotNull(connection, "payroll_record_segments", "salary_configuration_id");

        assertThat(hasConstraint(
                connection, "attendance_settings", "uk_attendance_settings_organization"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_records", "fk_payroll_record_salary_configuration"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_records", "ck_payroll_record_leave_units"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_records", "ck_payroll_record_net_amount"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_record_segments", "uk_payroll_record_segment_sequence"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_record_segments", "ck_payroll_segment_units"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_record_segments", "ck_payroll_segment_amounts"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_record_segments", "ck_payroll_segment_currency"))
                .isTrue();
        assertThat(hasConstraint(
                connection, "payroll_record_segments", "ck_payroll_segment_frequency"))
                .isTrue();
        assertThat(constraintDefinition(
                connection, "payroll_records", "fk_payroll_record_salary_configuration"))
                .contains("NOT VALID");
        assertThat(constraintDefinition(
                connection, "payroll_records", "ck_payroll_record_net_amount"))
                .contains("formula_version", "net_amount");

        // Phase 6 reporting/profile additions (V7).
        assertThat(columnTypes).containsEntry("organizations.version", "bigint");
        assertColumnNotNull(connection, "organizations", "version");
        assertThat(hasIndex(
                connection, "attendance_events",
                "idx_attendance_events_org_date_employee_time")).isTrue();
        assertThat(hasIndex(
                connection, "payroll_records",
                "idx_payroll_records_org_employee_period")).isTrue();
        assertThat(hasIndex(
                connection, "payroll_records",
                "idx_payroll_records_org_config_status")).isTrue();
        assertThat(hasIndex(
                connection, "payroll_record_segments",
                "idx_payroll_segments_org_config")).isTrue();
        assertThat(hasIndex(
                connection, "payroll_snapshot_lines",
                "idx_payroll_snapshot_lines_org_record")).isTrue();
    }

    private void assertV8BootstrapState(Connection connection) throws SQLException {
        assertThat(hasConstraint(
                connection, "platform_admin_bootstrap_state",
                "platform_admin_bootstrap_state_singleton_chk")).isTrue();
        assertThat(hasConstraint(
                connection, "platform_admin_bootstrap_state",
                "platform_admin_bootstrap_state_consumed_chk")).isTrue();
        assertThat(hasTrigger(
                connection, "platform_admin_bootstrap_state",
                "platform_admin_bootstrap_state_immutable")).isTrue();
        assertThat(hasTrigger(
                connection, "platform_admins",
                "platform_admins_mark_bootstrap_consumed")).isTrue();
        assertThat(hasFunction(connection, "platform_admin_bootstrap_state_guard")).isTrue();
        assertThat(hasFunction(connection, "platform_admin_bootstrap_mark_consumed")).isTrue();

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT consumed FROM \"" + SCHEMA + "\".platform_admin_bootstrap_state "
                        + "WHERE singleton = true")) {
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBoolean("consumed")).isFalse();
            }
        }
    }

    private void assertV8LimiterSchema(Connection connection) throws SQLException {
        assertThat(hasConstraint(
                connection, "platform_admin_login_attempts",
                "platform_admin_login_attempts_hmac_len_chk")).isTrue();
        assertThat(hasConstraint(
                connection, "platform_admin_login_attempts",
                "platform_admin_login_attempts_count_chk")).isTrue();
        assertThat(hasIndex(
                connection, "platform_admin_login_attempts",
                "idx_platform_admin_login_attempts_window_start")).isTrue();
        assertThat(hasFunction(connection, "platform_admin_login_cleanup")).isTrue();
        assertThat(hasFunction(connection, "platform_admin_login_acquire")).isTrue();
    }

    private boolean hasFunction(Connection connection, String function)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM pg_proc p "
                        + "JOIN pg_namespace n ON n.oid = p.pronamespace "
                        + "WHERE n.nspname = ? AND p.proname = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, function);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private boolean hasTrigger(Connection connection, String table, String trigger)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM pg_trigger t "
                        + "JOIN pg_class c ON c.oid = t.tgrelid "
                        + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                        + "WHERE n.nspname = ? AND c.relname = ? AND t.tgname = ? "
                        + "AND NOT t.tgisinternal")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, trigger);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private void assertNumericColumn(
            Connection connection, String table, String column, int precision, int scale)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT numeric_precision, numeric_scale FROM information_schema.columns "
                        + "WHERE table_schema = ? AND table_name = ? AND column_name = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, column);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(precision);
                assertThat(rows.getInt(2)).isEqualTo(scale);
            }
        }
    }

    private void assertColumnNotNull(Connection connection, String table, String column)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT is_nullable FROM information_schema.columns "
                        + "WHERE table_schema = ? AND table_name = ? AND column_name = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, column);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("NO");
            }
        }
    }

    private String constraintDefinition(Connection connection, String table, String constraint)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c "
                        + "JOIN pg_class t ON t.oid = c.conrelid "
                        + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                        + "WHERE n.nspname = ? AND t.relname = ? AND c.conname = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, constraint);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    private boolean hasConstraint(Connection connection, String table, String constraint)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.table_constraints "
                        + "WHERE table_schema = ? AND table_name = ? "
                        + "AND constraint_name = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, constraint);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private boolean hasIndex(Connection connection, String table, String index)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM pg_indexes WHERE schemaname = ? "
                        + "AND tablename = ? AND indexname = ?")) {
            statement.setString(1, SCHEMA);
            statement.setString(2, table);
            statement.setString(3, index);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private void validateHibernateMapping(String schema) {
        Map<String, Object> settings = new HashMap<>();
        settings.put(AvailableSettings.DATASOURCE, dataSource);
        settings.put(AvailableSettings.PHYSICAL_NAMING_STRATEGY,
                CamelCaseToUnderscoresNamingStrategy.class.getName());
        settings.put(AvailableSettings.DEFAULT_SCHEMA, schema);
        settings.put(AvailableSettings.HBM2DDL_AUTO, "validate");
        settings.put(AvailableSettings.JAKARTA_HBM2DDL_DATABASE_ACTION, "validate");

        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySettings(settings)
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            sources.addAnnotatedClass(Organization.class);
            sources.addAnnotatedClass(PlatformAdmin.class);
            sources.addAnnotatedClass(PlatformAdminBootstrapState.class);
            sources.addAnnotatedClass(Employee.class);
            sources.addAnnotatedClass(AttendanceSettings.class);
            sources.addAnnotatedClass(AttendanceSchedule.class);
            sources.addAnnotatedClass(EmployeeScheduleAssignment.class);
            sources.addAnnotatedClass(AttendanceEvent.class);
            sources.addAnnotatedClass(DailyAttendance.class);
            sources.addAnnotatedClass(LeaveType.class);
            sources.addAnnotatedClass(LeaveRequest.class);
            sources.addAnnotatedClass(Holiday.class);
            sources.addAnnotatedClass(AttendanceCorrection.class);
            sources.addAnnotatedClass(AttendanceAuditRecord.class);
            sources.addAnnotatedClass(SalaryConfiguration.class);
            sources.addAnnotatedClass(SalaryComponent.class);
            sources.addAnnotatedClass(PayrollPeriod.class);
            sources.addAnnotatedClass(PayrollRecord.class);
            sources.addAnnotatedClass(PayrollRecordSegment.class);
            sources.addAnnotatedClass(PayrollSnapshotLine.class);

            Metadata metadata = sources.buildMetadata();
            SchemaManagementToolCoordinator.process(
                    metadata, registry, settings, DelayedDropRegistryNotAvailableImpl.INSTANCE);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private static void assertIsolatedTestDatabase(Connection connection) throws SQLException {
        assertThat(connection.getMetaData().getURL()).endsWith("/salaryai_test");
        assertThat(connection.getMetaData().getUserName()).isEqualTo("salaryai_test_user");
    }
}
