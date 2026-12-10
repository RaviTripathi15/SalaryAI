package com.salaryai.salaryaiapi.organization;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** PostgreSQL-only proof of the V9 organization login limiter. */
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrganizationLoginLimiterMigrationTest {

    private static final String BASE_SCHEMA =
            "phase7b_org_" + UUID.randomUUID().toString().replace("-", "");
    private static final int WINDOW_SECONDS = 3600;

    @Autowired
    private DataSource dataSource;

    @Test
    void freshMigrationCreatesOrganizationLimiterInItsOwnNamespace()
            throws SQLException {

        String schema = BASE_SCHEMA + "_fresh";
        try {
            createSchema(schema);
            assertThat(migrate(schema)).isEqualTo(9);

            byte[] source = hmac(1);
            try (Connection connection = connection()) {
                assertThat(acquire(connection, schema,
                        "organization_login_acquire", source,
                        10, 100, WINDOW_SECONDS)).isTrue();
                assertThat(countAttempts(connection, schema,
                        "organization_login_attempts")).isEqualTo(1);
                assertThat(countAttempts(connection, schema,
                        "platform_admin_login_attempts")).isZero();

                assertThat(acquire(connection, schema,
                        "platform_admin_login_acquire", source,
                        10, 100, WINDOW_SECONDS)).isTrue();
                assertThat(countAttempts(connection, schema,
                        "organization_login_attempts")).isEqualTo(1);
                assertThat(countAttempts(connection, schema,
                        "platform_admin_login_attempts")).isEqualTo(1);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void organizationThrottleDoesNotConsumePlatformAdminBudget()
            throws SQLException {

        String schema = BASE_SCHEMA + "_namespaces";
        try {
            createSchema(schema);
            migrate(schema);

            byte[] source = hmac(2);
            try (Connection connection = connection()) {
                assertThat(acquire(connection, schema,
                        "organization_login_acquire", source,
                        2, 100, WINDOW_SECONDS)).isTrue();
                assertThat(acquire(connection, schema,
                        "organization_login_acquire", source,
                        2, 100, WINDOW_SECONDS)).isTrue();
                assertThat(acquire(connection, schema,
                        "organization_login_acquire", source,
                        2, 100, WINDOW_SECONDS)).isFalse();

                assertThat(acquire(connection, schema,
                        "platform_admin_login_acquire", source,
                        2, 100, WINDOW_SECONDS)).isTrue();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void concurrentAcquisitionsFromOneSourceRespectTheSharedLimit()
            throws Exception {

        String schema = BASE_SCHEMA + "_concurrency";
        try {
            createSchema(schema);
            migrate(schema);

            byte[] source = hmac(3);
            int permitted = runConcurrentAcquisitions(
                    schema, 32, 32, source, 10, 100, WINDOW_SECONDS);

            assertThat(permitted).isEqualTo(10);
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void cleanupRemovesExpiredWindowsButPreservesCurrentWindow()
            throws SQLException {

        String schema = BASE_SCHEMA + "_cleanup";
        try {
            createSchema(schema);
            migrate(schema);

            byte[] source = hmac(4);
            Instant currentWindow = Instant.ofEpochSecond(
                    (long) (Math.floor(Instant.now().getEpochSecond() / 300.0) * 300));
            Instant expiredWindow = currentWindow.minusSeconds(600);

            try (Connection connection = connection()) {
                insertAttempt(connection, schema, source, expiredWindow, 3);
                insertAttempt(connection, schema, source, currentWindow, 2);

                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT \"" + schema + "\".organization_login_cleanup(300)")) {
                    try (ResultSet rows = statement.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                        assertThat(rows.getLong(1)).isEqualTo(1);
                    }
                }

                assertThat(countAttempts(connection, schema,
                        "organization_login_attempts")).isEqualTo(1);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void rotationCombinesCurrentAndPreviousKeyBucketsForTheSameSource()
            throws SQLException {

        String schema = BASE_SCHEMA + "_rotation";
        try {
            createSchema(schema);
            migrate(schema);

            byte[] oldHmac = hmac(5);
            byte[] newHmac = hmac(6);

            try (Connection connection = connection()) {
                for (int i = 0; i < 9; i++) {
                    assertThat(acquire(connection, schema,
                            "organization_login_acquire", "old", oldHmac,
                            null, null, 10, 100, WINDOW_SECONDS)).isTrue();
                }

                assertThat(acquire(connection, schema,
                        "organization_login_acquire", "new", newHmac,
                        "old", oldHmac, 10, 100, WINDOW_SECONDS)).isTrue();
                assertThat(acquire(connection, schema,
                        "organization_login_acquire", "new", newHmac,
                        "old", oldHmac, 10, 100, WINDOW_SECONDS)).isFalse();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void invalidSourceHmacLengthIsRejectedByDatabaseConstraint()
            throws SQLException {

        String schema = BASE_SCHEMA + "_invalid";
        try {
            createSchema(schema);
            migrate(schema);

            try (Connection connection = connection()) {
                org.assertj.core.api.Assertions.assertThatThrownBy(
                                () -> insertAttempt(connection, schema,
                                        new byte[31], Instant.now(), 1))
                        .isInstanceOf(SQLException.class);
            }
        } finally {
            dropSchema(schema);
        }
    }

    private int runConcurrentAcquisitions(
            String schema,
            int threads,
            int attempts,
            byte[] fixedSource,
            int maxAttempts,
            int maxSources,
            int windowSeconds) throws Exception {

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < attempts; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    try (Connection connection = connection()) {
                        return acquire(connection, schema,
                                "organization_login_acquire", fixedSource,
                                maxAttempts, maxSources, windowSeconds);
                    }
                }));
            }
            start.countDown();

            int permitted = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(60, TimeUnit.SECONDS)) {
                    permitted++;
                }
            }
            return permitted;
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean acquire(
            Connection connection,
            String schema,
            String function,
            byte[] currentHmac,
            int maxAttempts,
            int maxSources,
            int windowSeconds) throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT \"" + schema + "\"." + function + "(?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, "current");
            statement.setBytes(2, currentHmac);
            statement.setString(3, null);
            statement.setBytes(4, null);
            statement.setInt(5, windowSeconds);
            statement.setInt(6, maxAttempts);
            statement.setInt(7, maxSources);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() && rows.getBoolean(1);
            }
        }
    }

    private boolean acquire(
            Connection connection,
            String schema,
            String function,
            String currentKeyId,
            byte[] currentHmac,
            String previousKeyId,
            byte[] previousHmac,
            int maxAttempts,
            int maxSources,
            int windowSeconds) throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT \"" + schema + "\"." + function + "(?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, currentKeyId);
            statement.setBytes(2, currentHmac);
            statement.setString(3, previousKeyId);
            statement.setBytes(4, previousHmac);
            statement.setInt(5, windowSeconds);
            statement.setInt(6, maxAttempts);
            statement.setInt(7, maxSources);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() && rows.getBoolean(1);
            }
        }
    }

    private void insertAttempt(
            Connection connection,
            String schema,
            byte[] source,
            Instant windowStart,
            int count) throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO \"" + schema + "\".organization_login_attempts "
                        + "(key_id, source_hmac, window_start, attempt_count, last_attempt_at) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            statement.setString(1, "current");
            statement.setBytes(2, source);
            statement.setTimestamp(3, Timestamp.from(windowStart));
            statement.setInt(4, count);
            statement.setTimestamp(5, Timestamp.from(Instant.now()));
            statement.executeUpdate();
        }
    }

    private long countAttempts(Connection connection, String schema, String table)
            throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM \"" + schema + "\"." + table)) {
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    private int migrate(String schema) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .baselineOnMigrate(false)
                .validateOnMigrate(true)
                .load()
                .migrate()
                .migrationsExecuted;
    }

    private void createSchema(String schema) throws SQLException {
        try (Connection connection = connection()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA \"" + schema + "\"");
            }
        }
    }

    private void dropSchema(String schema) throws SQLException {
        try (Connection connection = connection()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private Connection connection() throws SQLException {
        Connection connection = dataSource.getConnection();
        assertThat(connection.getMetaData().getURL()).endsWith("/salaryai_test");
        assertThat(connection.getMetaData().getUserName()).isEqualTo("salaryai_test_user");
        return connection;
    }

    private static byte[] hmac(int seed) {
        byte[] source = new byte[32];
        for (int i = 0; i < source.length; i++) {
            source[i] = (byte) (seed + i * 31);
        }
        return source;
    }
}
