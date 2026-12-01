package com.salaryai.salaryaiapi.admin;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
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
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PostgreSQL-only proof of V8 bootstrap state and shared limiter behavior. */
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase7aSecurityMigrationTest {

    private static final String BASE_SCHEMA =
            "phase7a_sec_" + UUID.randomUUID().toString().replace("-", "");
    private static final String FRESH_SCHEMA = BASE_SCHEMA + "_fresh";
    private static final String LEGACY_SCHEMA = BASE_SCHEMA + "_legacy";
    private static final int WINDOW_SECONDS = 3600;

    @Autowired
    private DataSource dataSource;

    @Test
    void freshBootstrapStateIsUnconsumedUntilAnAdministratorIsInserted()
            throws SQLException {

        try {
            createSchema(FRESH_SCHEMA);
            migrate(FRESH_SCHEMA, null);

            assertThat(isConsumed(FRESH_SCHEMA)).isFalse();

            insertAdministrator(FRESH_SCHEMA, "fresh@example.com");

            assertThat(isConsumed(FRESH_SCHEMA)).isTrue();
            assertThat(consumedAt(FRESH_SCHEMA)).isNotNull();
        } finally {
            dropSchema(FRESH_SCHEMA);
        }
    }

    @Test
    void existingAdministratorsAreMarkedConsumedDuringV8Upgrade() throws SQLException {
        try {
            createSchema(LEGACY_SCHEMA);
            migrate(LEGACY_SCHEMA, "7");
            insertAdministrator(LEGACY_SCHEMA, "legacy@example.com");
            migrate(LEGACY_SCHEMA, "8");

            assertThat(isConsumed(LEGACY_SCHEMA)).isTrue();
            assertThat(consumedAt(LEGACY_SCHEMA)).isNotNull();

            try (Connection connection = connection()) {
                try (Statement statement = connection.createStatement()) {
                    statement.executeUpdate("DELETE FROM \"" + LEGACY_SCHEMA
                            + "\".platform_admins");
                }
            }
            assertThat(isConsumed(LEGACY_SCHEMA)).isTrue();
        } finally {
            dropSchema(LEGACY_SCHEMA);
        }
    }

    @Test
    void concurrentAcquisitionsFromOneSourceRespectTheSharedLimit()
            throws Exception {

        String schema = FRESH_SCHEMA + "_concurrency";
        try {
            createSchema(schema);
            migrate(schema, null);
            byte[] source = hmac(11);

            int permitted = runConcurrentAcquisitions(
                    schema, 1, 32, 32, source, 10, 100, WINDOW_SECONDS);

            assertThat(permitted).isEqualTo(10);
            try (Connection connection = connection()) {
                assertThat(acquire(connection, schema, "current", source,
                        null, null, 10, 100, WINDOW_SECONDS)).isFalse();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void rotationCombinesCurrentAndPreviousKeyBucketsForTheSameSource()
            throws SQLException {

        String schema = FRESH_SCHEMA + "_rotation";
        try {
            createSchema(schema);
            migrate(schema, null);
            byte[] oldHmac = hmac(31);
            byte[] newHmac = hmac(32);

            try (Connection connection = connection()) {
                for (int i = 0; i < 9; i++) {
                    assertThat(acquire(connection, schema, "old", oldHmac,
                            null, null, 10, 100, WINDOW_SECONDS)).isTrue();
                }

                assertThat(acquire(connection, schema, "new", newHmac,
                        "old", oldHmac, 10, 100, WINDOW_SECONDS)).isTrue();
                assertThat(acquire(connection, schema, "new", newHmac,
                        "old", oldHmac, 10, 100, WINDOW_SECONDS)).isFalse();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void globalSourceCapIsAtomicAndExistingSourcesRemainUsable() throws Exception {
        String schema = FRESH_SCHEMA + "_cap";
        try {
            createSchema(schema);
            migrate(schema, null);

            List<byte[]> sources = new ArrayList<>();
            for (int i = 1; i <= 8; i++) {
                sources.add(hmac(i));
            }

            int permitted = runConcurrentAcquisitions(
                    schema, 8, 8, 8, null, 2, 3, WINDOW_SECONDS);

            assertThat(permitted).isEqualTo(3);

            try (Connection connection = connection()) {
                List<byte[]> activeSources = activeSourceHmacs(connection, schema);
                assertThat(activeSources).hasSize(3);

                byte[] existingSource = activeSources.get(0);
                byte[] inactiveSource = sources.stream()
                        .filter(source -> activeSources.stream()
                                .noneMatch(active -> HexFormat.of()
                                        .formatHex(active)
                                        .equals(HexFormat.of().formatHex(source))))
                        .findFirst()
                        .orElseThrow();

                assertThat(acquire(connection, schema, "current", existingSource,
                        null, null, 2, 3, WINDOW_SECONDS)).isTrue();
                assertThat(acquire(connection, schema, "current", inactiveSource,
                        null, null, 2, 3, WINDOW_SECONDS)).isFalse();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void cleanupRemovesExpiredWindowsButPreservesCurrentWindow() throws SQLException {
        String schema = FRESH_SCHEMA + "_cleanup";
        try {
            createSchema(schema);
            migrate(schema, null);

            byte[] source = hmac(21);
            Instant currentWindow = Instant.ofEpochSecond(
                    (long) (Math.floor(Instant.now().getEpochSecond() / 300.0) * 300));
            Instant expiredWindow = currentWindow.minusSeconds(600);

            try (Connection connection = connection()) {
                insertAttempt(connection, schema, source, expiredWindow, 3);
                insertAttempt(connection, schema, source, currentWindow, 2);

                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT \"" + schema + "\".platform_admin_login_cleanup(300)")) {
                    try (ResultSet rows = statement.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                        assertThat(rows.getLong(1)).isEqualTo(1);
                    }
                }

                assertThat(countAttempts(connection, schema)).isEqualTo(1);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void invalidSourceHmacLengthIsRejectedByDatabaseConstraint() throws SQLException {
        String schema = FRESH_SCHEMA + "_invalid";
        try {
            createSchema(schema);
            migrate(schema, null);

            try (Connection connection = connection()) {
                assertThatThrownBy(() -> insertAttempt(
                        connection, schema, new byte[31], Instant.now(), 1))
                        .isInstanceOf(SQLException.class);
            }
        } finally {
            dropSchema(schema);
        }
    }

    private int runConcurrentAcquisitions(
            String schema,
            int sourceCount,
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
                final int index = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    byte[] source = fixedSource != null
                            ? fixedSource
                            : hmac(index + 1);
                    try (Connection connection = connection()) {
                        return acquire(connection, schema, "current", source,
                                null, null, maxAttempts, maxSources, windowSeconds);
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
            String currentKeyId,
            byte[] currentHmac,
            String previousKeyId,
            byte[] previousHmac,
            int maxAttempts,
            int maxSources,
            int windowSeconds) throws SQLException {

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT \"" + schema + "\".platform_admin_login_acquire(?, ?, ?, ?, ?, ?, ?)")) {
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

    private void insertAdministrator(String schema, String email) throws SQLException {
        try (Connection connection = connection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO \"" + schema + "\".platform_admins "
                            + "(created_at, email, password_hash) VALUES (?, ?, ?)")) {
                statement.setTimestamp(1, Timestamp.from(Instant.now()));
                statement.setString(2, email);
                statement.setString(3, "not-a-real-hash");
                statement.executeUpdate();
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
                "INSERT INTO \"" + schema + "\".platform_admin_login_attempts "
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

    private List<byte[]> activeSourceHmacs(Connection connection, String schema)
            throws SQLException {

        List<byte[]> sources = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT source_hmac FROM \"" + schema + "\".platform_admin_login_attempts "
                        + "WHERE window_start >= now() - interval '1 hour' "
                        + "ORDER BY source_hmac")) {
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    sources.add(rows.getBytes("source_hmac"));
                }
            }
        }
        return sources;
    }

    private long countAttempts(Connection connection, String schema) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM \"" + schema + "\".platform_admin_login_attempts")) {
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getLong(1);
            }
        }
    }

    private boolean isConsumed(String schema) throws SQLException {
        try (Connection connection = connection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT consumed FROM \"" + schema
                            + "\".platform_admin_bootstrap_state WHERE singleton = true")) {
                try (ResultSet rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    return rows.getBoolean("consumed");
                }
            }
        }
    }

    private Instant consumedAt(String schema) throws SQLException {
        try (Connection connection = connection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT consumed_at FROM \"" + schema
                            + "\".platform_admin_bootstrap_state WHERE singleton = true")) {
                try (ResultSet rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    Timestamp timestamp = rows.getTimestamp("consumed_at");
                    return timestamp == null ? null : timestamp.toInstant();
                }
            }
        }
    }

    private void migrate(String schema, String target) {
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .schemas(schema)
                .baselineOnMigrate(false)
                .validateOnMigrate(true);
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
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
