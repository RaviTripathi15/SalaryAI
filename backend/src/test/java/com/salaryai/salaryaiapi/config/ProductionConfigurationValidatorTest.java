package com.salaryai.salaryaiapi.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigurationValidatorTest {

    private static final String SECRET_VALUE = "configured-db-secret-not-for-output";

    private static final String[] SAFE_PROPERTIES = {
            "spring.flyway.enabled=true",
            "spring.flyway.baseline-on-migrate=false",
            "spring.flyway.validate-on-migrate=true",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.jpa.show-sql=false",
            "logging.level.org.hibernate.SQL=WARN",
            "logging.level.org.hibernate.orm.jdbc.bind=WARN",
            "logging.level.org.hibernate.type.descriptor.sql.BasicBinder=WARN",
            "DB_URL=configured-db-url",
            "DB_USERNAME=configured-db-user",
            "DB_PASSWORD=" + SECRET_VALUE,
            "spring.datasource.url=configured-db-url",
            "spring.datasource.username=configured-db-user",
            "spring.datasource.password=" + SECRET_VALUE,
            "salaryai.security.csrf.cookie-secure=true",
            "salaryai.security.csrf.cookie-http-only=true",
            "salaryai.security.csrf.same-site=Lax",
            "salaryai.security.login-limiter.hmac-key=configured-hmac-key-with-sufficient-length",
            "salaryai.security.login-limiter.current-key-id=current",
            "salaryai.security.login-limiter.previous-key-id=previous",
            "salaryai.security.login-limiter.max-attempts=10",
            "salaryai.security.login-limiter.max-active-sources=10000"
    };

    @Test
    void acceptsSafeProductionConfiguration() {
        assertThatCode(() ->
                new ProductionConfigurationValidator(safeEnvironment()).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void validatorBeanIsActiveOnlyUnderProdProfile() {
        runnerWithProfile("test").run(context -> {
            assertThat(context.getStartupFailure()).isNull();
            assertThat(context.getBeansOfType(ProductionConfigurationValidator.class))
                    .isEmpty();
        });

        runnerWithProfile("prod").run(context -> {
            assertThat(context.getStartupFailure()).isNull();
            assertThat(context.getBeansOfType(ProductionConfigurationValidator.class))
                    .hasSize(1);
        });
    }

    @Test
    void rejectsDisabledFlyway() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("spring.flyway.enabled", "false");

        assertValidationFailure(environment, "spring.flyway.enabled must be true");
    }

    @Test
    void rejectsUnsafeFlywayValidationSettings() {
        MockEnvironment baseline = safeEnvironment();
        baseline.setProperty("spring.flyway.baseline-on-migrate", "true");
        assertValidationFailure(
                baseline, "spring.flyway.baseline-on-migrate must be false");

        MockEnvironment validation = safeEnvironment();
        validation.setProperty("spring.flyway.validate-on-migrate", "false");
        assertValidationFailure(
                validation, "spring.flyway.validate-on-migrate must be true");
    }

    @Test
    void rejectsHibernateSchemaManagementOtherThanValidate() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("spring.jpa.hibernate.ddl-auto", "update");

        assertValidationFailure(
                environment, "spring.jpa.hibernate.ddl-auto must be validate");
    }

    @Test
    void rejectsSqlStatementLogging() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("spring.jpa.show-sql", "true");

        assertValidationFailure(environment, "spring.jpa.show-sql must be false");
    }

    @Test
    void rejectsVerboseHibernateSqlLoggers() {
        List<String> loggers = List.of(
                "logging.level.org.hibernate.SQL",
                "logging.level.org.hibernate.orm.jdbc.bind",
                "logging.level.org.hibernate.type.descriptor.sql.BasicBinder");

        for (String logger : loggers) {
            for (String level : List.of("DEBUG", "TRACE")) {
                MockEnvironment environment = safeEnvironment();
                environment.setProperty(logger, level);

                assertValidationFailure(
                        environment, logger + " must not enable SQL logging");
            }
        }
    }

    @Test
    void rejectsMissingRequiredEnvironmentVariablesByNameOnly() {
        for (String variable : List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD")) {
            MockEnvironment environment = safeEnvironment();
            environment.setProperty(variable, "");

            assertValidationFailure(
                    environment, "required environment variable is missing: " + variable);
        }
    }

    @Test
    void rejectsDatasourceNotBoundToRequiredEnvironmentVariables() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("spring.datasource.url", "different-url");

        assertValidationFailure(
                environment,
                "spring.datasource.url must resolve from DB_URL");
    }

    @Test
    void rejectsDataSourcePasswordNotBoundToRequiredEnvironmentVariable() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("spring.datasource.password", "different-password");

        assertValidationFailure(
                environment,
                "spring.datasource.password must resolve from DB_PASSWORD");
    }

    @Test
    void rejectsUnsafeCsrfCookieConfiguration() {
        MockEnvironment insecure = safeEnvironment();
        insecure.setProperty("salaryai.security.csrf.cookie-secure", "false");
        assertValidationFailure(
                insecure, "salaryai.security.csrf.cookie-secure must be true");

        MockEnvironment readable = safeEnvironment();
        readable.setProperty("salaryai.security.csrf.cookie-http-only", "false");
        assertValidationFailure(
                readable, "salaryai.security.csrf.cookie-http-only must be true");

        MockEnvironment sameSite = safeEnvironment();
        sameSite.setProperty("salaryai.security.csrf.same-site", "None");
        assertValidationFailure(
                sameSite, "salaryai.security.csrf.same-site must be Lax or Strict");
    }

    @Test
    void rejectsMissingOrWeakLimiterKeyConfiguration() {
        MockEnvironment missingKey = safeEnvironment();
        missingKey.setProperty("salaryai.security.login-limiter.hmac-key", "");
        assertValidationFailure(
                missingKey, "salaryai.security.login-limiter.hmac-key is required");

        MockEnvironment shortKey = safeEnvironment();
        shortKey.setProperty("salaryai.security.login-limiter.hmac-key", "short-key");
        assertValidationFailure(
                shortKey,
                "salaryai.security.login-limiter.hmac-key must be at least 32 characters");
    }

    @Test
    void rejectsProductionAttemptPolicyOtherThanTen() {
        for (String value : new String[] {"5", "101"}) {
            MockEnvironment environment = safeEnvironment();
            environment.setProperty(
                    "salaryai.security.login-limiter.max-attempts", value);
            assertValidationFailure(
                    environment,
                    "salaryai.security.login-limiter.max-attempts must be 10");
        }
    }

    @Test
    void rejectsNonPositiveActiveSourceCap() {
        MockEnvironment cap = safeEnvironment();
        cap.setProperty("salaryai.security.login-limiter.max-active-sources", "0");
        assertValidationFailure(
                cap, "salaryai.security.login-limiter.max-active-sources must be positive");
    }

    @Test
    void rejectsRotationKeyIdsThatCollideIgnoringCase() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty(
                "salaryai.security.login-limiter.previous-hmac-key",
                "configured-previous-hmac-key-with-sufficient-length");
        environment.setProperty(
                "salaryai.security.login-limiter.current-key-id", "Current");
        environment.setProperty(
                "salaryai.security.login-limiter.previous-key-id", "CURRENT");

        assertValidationFailure(
                environment,
                "salaryai.security.login-limiter.previous-key-id must be distinct");
    }

    @Test
    void productionPropertiesKeepBootstrapDisabledAndSqlLoggingQuiet()
            throws IOException {

        Properties production = load("application-prod.properties");

        assertThat(production.getProperty("salaryai.admin-bootstrap.enabled"))
                .isEqualTo("false");
        assertThat(production.getProperty("spring.flyway.enabled"))
                .isEqualTo("true");
        assertThat(production.getProperty("spring.jpa.hibernate.ddl-auto"))
                .isEqualTo("validate");
        assertThat(production.getProperty("spring.jpa.show-sql"))
                .isEqualTo("false");
        assertThat(production.getProperty("logging.level.org.hibernate.SQL"))
                .isEqualTo("WARN");
        assertThat(production.getProperty("logging.level.org.hibernate.orm.jdbc.bind"))
                .isEqualTo("WARN");
        assertThat(production.getProperty(
                "logging.level.org.hibernate.type.descriptor.sql.BasicBinder"))
                .isEqualTo("WARN");
        assertThat(production.getProperty("salaryai.security.csrf.cookie-secure"))
                .isEqualTo("true");
        assertThat(production.getProperty("salaryai.security.csrf.cookie-http-only"))
                .isEqualTo("true");
        assertThat(production.getProperty("salaryai.security.csrf.same-site"))
                .isEqualTo("Lax");

        List<String> baseProperties = Files.readAllLines(
                Path.of("src", "main", "resources", "application.properties"));
        assertThat(baseProperties)
                .contains("salaryai.admin-bootstrap.enabled=false")
                .contains("spring.jpa.hibernate.ddl-auto=none")
                .doesNotContain("spring.profiles.active=local");
    }

    private static ApplicationContextRunner runnerWithProfile(String profile) {
        return new ApplicationContextRunner()
                .withUserConfiguration(ProductionConfigurationValidator.class)
                .withInitializer(context ->
                        context.getEnvironment().setActiveProfiles(profile))
                .withPropertyValues(SAFE_PROPERTIES);
    }

    private static MockEnvironment safeEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        for (String value : SAFE_PROPERTIES) {
            int separator = value.indexOf('=');
            environment.setProperty(
                    value.substring(0, separator),
                    value.substring(separator + 1));
        }
        return environment;
    }

    private static void assertValidationFailure(
            MockEnvironment environment, String expectedMessage) {

        assertThatThrownBy(() ->
                new ProductionConfigurationValidator(environment).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(expectedMessage)
                .hasMessageNotContaining(SECRET_VALUE);
    }

    private static Properties load(String resource) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Objects.requireNonNull(
                ProductionConfigurationValidatorTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource),
                resource)) {

            properties.load(input);
        }
        return properties;
    }
}
