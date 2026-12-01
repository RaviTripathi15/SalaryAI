package com.salaryai.salaryaiapi.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_METHOD;

@SpringBootTest
@ActiveProfiles("test")
@Sql(
        scripts = "/sql/platform-admin-bootstrap-setup.sql",
        executionPhase = BEFORE_TEST_CLASS,
        config = @SqlConfig(separator = ";;;"))
@Sql(
        scripts = "/sql/platform-admin-bootstrap-reset.sql",
        executionPhase = BEFORE_TEST_METHOD,
        config = @SqlConfig(separator = ";;;"))
class PlatformAdminServiceBootstrapTest {

    private static final String PASSWORD = "Bootstrap-Integration-Secret-9f3a";

    @Autowired
    private PlatformAdminRepository platformAdminRepository;

    @Autowired
    private PlatformAdminBootstrapStateRepository bootstrapStateRepository;

    @Autowired
    private PlatformAdminService platformAdminService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void validBootstrapCreatesAdminAndConsumesDurableState() {
        String email = uniqueEmail();

        PlatformAdmin admin = platformAdminService.createInitialAdmin(
                "  " + email.toUpperCase(Locale.ROOT) + "  ", PASSWORD);

        assertThat(admin.getEmail()).isEqualTo(email);
        assertThat(admin.getPasswordHash())
                .isNotEqualTo(PASSWORD)
                .startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();
        assertThat(platformAdminRepository.count()).isEqualTo(1);
        assertThat(bootstrapStateRepository.findConsumed()).isTrue();
    }

    @Test
    void deletingAllAdministratorsDoesNotReactivateBootstrap() {
        String email = uniqueEmail();

        platformAdminService.createInitialAdmin(email, PASSWORD);
        platformAdminRepository.deleteAll();

        assertThat(platformAdminRepository.count()).isZero();
        assertThat(bootstrapStateRepository.findConsumed()).isTrue();
        assertThatThrownBy(() ->
                platformAdminService.createInitialAdmin(uniqueEmail(), PASSWORD))
                .isInstanceOf(PlatformAdminService.SetupAlreadyCompletedException.class)
                .hasMessageContaining("already been completed")
                .hasMessageNotContaining(PASSWORD);
    }

    @Test
    void staleRunnerCredentialsFailClosedAfterAdministratorsAreDeleted() {
        String email = uniqueEmail();

        platformAdminService.createInitialAdmin(email, PASSWORD);
        platformAdminRepository.deleteAll();

        PlatformAdminBootstrapRunner runner = new PlatformAdminBootstrapRunner(
                platformAdminService, true, email, PASSWORD);

        assertThatThrownBy(() -> runner.run(
                new org.springframework.boot.DefaultApplicationArguments(new String[0])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("still configured")
                .hasMessageNotContaining(PASSWORD);
    }

    @Test
    void bootstrapStateCannotBeDeletedOrResetByApplicationSql() {
        platformAdminService.createInitialAdmin(uniqueEmail(), PASSWORD);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM platform_admin_bootstrap_state WHERE singleton = true"))
                .hasMessageContaining("bootstrap state is immutable");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE platform_admin_bootstrap_state SET consumed = false WHERE singleton = true"))
                .hasMessageContaining("cannot be reset");

        assertThat(bootstrapStateRepository.findConsumed()).isTrue();
    }

    @Test
    void existingAdminPreventsSecondBootstrap() {
        String firstEmail = uniqueEmail();
        String secondEmail = uniqueEmail();

        platformAdminService.createInitialAdmin(firstEmail, PASSWORD);

        assertThatThrownBy(() ->
                platformAdminService.createInitialAdmin(secondEmail, PASSWORD))
                .isInstanceOf(PlatformAdminService.SetupAlreadyCompletedException.class)
                .hasMessageContaining("already been completed")
                .hasMessageNotContaining(PASSWORD);

        assertThat(platformAdminRepository.count()).isEqualTo(1);
        assertThat(platformAdminRepository.findByEmail(secondEmail)).isEmpty();
    }

    @Test
    void concurrentBootstrapAttemptsCreateOnlyOneAdministrator() throws Exception {
        String email = uniqueEmail();
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<PlatformAdmin>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return transactionTemplate.execute(status ->
                            platformAdminService.createInitialAdmin(email, PASSWORD));
                }));
            }
            start.countDown();

            int successes = 0;
            for (Future<PlatformAdmin> future : futures) {
                try {
                    assertThat(future.get(60, TimeUnit.SECONDS)).isNotNull();
                    successes++;
                } catch (ExecutionException exception) {
                    assertThat(exception.getCause())
                            .isInstanceOf(PlatformAdminService.SetupAlreadyCompletedException.class);
                }
            }

            assertThat(successes).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        assertThat(platformAdminRepository.count()).isEqualTo(1);
        PlatformAdmin saved = platformAdminRepository.findByEmail(email).orElseThrow();
        assertThat(passwordEncoder.matches(PASSWORD, saved.getPasswordHash())).isTrue();
        assertThat(bootstrapStateRepository.findConsumed()).isTrue();
    }

    private static String uniqueEmail() {
        return "bootstrap-" + UUID.randomUUID() + "@example.com";
    }
}
