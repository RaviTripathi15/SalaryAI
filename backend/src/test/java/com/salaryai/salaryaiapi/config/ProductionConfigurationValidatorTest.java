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
            "server.forward-headers-strategy=none",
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
            "server.servlet.session.cookie.secure=true",
            "server.servlet.session.cookie.http-only=true",
            "server.servlet.session.cookie.same-site=Lax",
            "salaryai.security.login-limiter.hmac-key=configured-hmac-key-with-sufficient-length",
            "salaryai.security.login-limiter.current-key-id=current",
            "salaryai.security.login-limiter.previous-key-id=previous",
            "salaryai.security.login-limiter.max-attempts=10",
            "salaryai.security.login-limiter.max-active-sources=10000",
            "salaryai.security.organization-login-limiter.max-attempts=10",
            "salaryai.security.organization-login-limiter.max-active-sources=10000",
            "spring.datasource.hikari.maximum-pool-size=10",
            "spring.datasource.hikari.minimum-idle=2",
            "spring.datasource.hikari.connection-timeout=10000",
            "spring.datasource.hikari.validation-timeout=5000",
            "spring.datasource.hikari.idle-timeout=600000",
            "spring.datasource.hikari.max-lifetime=1800000",
            "spring.datasource.hikari.keepalive-time=120000",
            "spring.datasource.hikari.data-source-properties.sslmode=verify-full",
            "salaryai.security.trusted-proxy-cidrs=10.0.0.0/8",
            "salaryai.security.trusted-proxy-hops=1"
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
    void rejectsFrameworkLevelForwardedHeaderTrust() {
        MockEnvironment environment = safeEnvironment();
        environment.setProperty("server.forward-headers-strategy", "framework");

        assertValidationFailure(
                environment, "server.forward-headers-strategy must be none");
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
    void rejectsUnsafeSessionCookieConfiguration() {
        MockEnvironment insecure = safeEnvironment();
        insecure.setProperty("server.servlet.session.cookie.secure", "false");
        assertValidationFailure(
                insecure, "server.servlet.session.cookie.secure must be true");

        MockEnvironment readable = safeEnvironment();
        readable.setProperty("server.servlet.session.cookie.http-only", "false");
        assertValidationFailure(
                readable, "server.servlet.session.cookie.http-only must be true");

        MockEnvironment sameSite = safeEnvironment();
        sameSite.setProperty("server.servlet.session.cookie.same-site", "None");
        assertValidationFailure(
                sameSite, "server.servlet.session.cookie.same-site must be Lax");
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
    void rejectsInvalidOrganizationLoginLimiterPolicy() {
        MockEnvironment attempts = safeEnvironment();
        attempts.setProperty(
                "salaryai.security.organization-login-limiter.max-attempts", "0");
        assertValidationFailure(
                attempts,
                "salaryai.security.organization-login-limiter.max-attempts must be positive");

        MockEnvironment cap = safeEnvironment();
        cap.setProperty(
                "salaryai.security.organization-login-limiter.max-active-sources", "0");
        assertValidationFailure(
                cap,
                "salaryai.security.organization-login-limiter.max-active-sources must be positive");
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
    void rejectsUnsafeDatabasePoolConfiguration() {
        MockEnvironment zeroPool = safeEnvironment();
        zeroPool.setProperty(
                "spring.datasource.hikari.maximum-pool-size", "0");
        assertValidationFailure(
                zeroPool,
                "spring.datasource.hikari.maximum-pool-size must be at least 1");

        MockEnvironment idleAboveMaximum = safeEnvironment();
        idleAboveMaximum.setProperty(
                "spring.datasource.hikari.minimum-idle", "11");
        assertValidationFailure(
                idleAboveMaximum,
                "spring.datasource.hikari.minimum-idle must not exceed");

        MockEnvironment lifetimeTooShort = safeEnvironment();
        lifetimeTooShort.setProperty(
                "spring.datasource.hikari.max-lifetime", "600000");
        assertValidationFailure(
                lifetimeTooShort,
                "spring.datasource.hikari.max-lifetime must be greater than");

        MockEnvironment keepaliveTooLong = safeEnvironment();
        keepaliveTooLong.setProperty(
                "spring.datasource.hikari.keepalive-time", "1800000");
        assertValidationFailure(
                keepaliveTooLong,
                "spring.datasource.hikari.keepalive-time must be less than");
    }

    @Test
    void rejectsInsecureOrConflictingDatabaseTlsConfiguration() {
        MockEnvironment disabled = safeEnvironment();
        disabled.setProperty(
                "spring.datasource.hikari.data-source-properties.sslmode",
                "disable");
        assertValidationFailure(
                disabled,
                "spring.datasource.hikari.data-source-properties.sslmode "
                        + "must be verify-full or verify-ca");

        MockEnvironment unauthenticated = safeEnvironment();
        unauthenticated.setProperty(
                "spring.datasource.hikari.data-source-properties.sslmode",
                "require");
        assertValidationFailure(
                unauthenticated,
                "spring.datasource.hikari.data-source-properties.sslmode "
                        + "must be verify-full or verify-ca");

        String message = "spring.datasource.url must not set ssl parameters";

        MockEnvironment urlOverride = safeEnvironment();
        String overrideUrl =
                "jdbc:postgresql://db.example/salaryai?sslmode=disable";
        urlOverride.setProperty("DB_URL", overrideUrl);
        urlOverride.setProperty("spring.datasource.url", overrideUrl);
        assertValidationFailure(urlOverride, message);

        MockEnvironment matchingUrl = safeEnvironment();
        String matchingUrlValue =
                "jdbc:postgresql://db.example/salaryai?sslmode=verify-full";
        matchingUrl.setProperty("DB_URL", matchingUrlValue);
        matchingUrl.setProperty("spring.datasource.url", matchingUrlValue);
        assertValidationFailure(matchingUrl, message);

        MockEnvironment duplicate = safeEnvironment();
        String duplicateUrl = "jdbc:postgresql://db.example/salaryai"
                + "?sslmode=verify-full&sslmode=disable";
        duplicate.setProperty("DB_URL", duplicateUrl);
        duplicate.setProperty("spring.datasource.url", duplicateUrl);
        assertValidationFailure(duplicate, message);

        MockEnvironment encodedKey = safeEnvironment();
        String encodedKeyUrl =
                "jdbc:postgresql://db.example/salaryai?ssl%6dode=disable";
        encodedKey.setProperty("DB_URL", encodedKeyUrl);
        encodedKey.setProperty("spring.datasource.url", encodedKeyUrl);
        assertValidationFailure(encodedKey, message);

        MockEnvironment sslDisabled = safeEnvironment();
        String sslDisabledUrl =
                "jdbc:postgresql://db.example/salaryai?ssl=false";
        sslDisabled.setProperty("DB_URL", sslDisabledUrl);
        sslDisabled.setProperty("spring.datasource.url", sslDisabledUrl);
        assertValidationFailure(sslDisabled, message);

        MockEnvironment verifierOverride = safeEnvironment();
        String verifierUrl = "jdbc:postgresql://db.example/salaryai"
                + "?sslhostnameverifier=org.postgresql.ssl.NonValidatingFactory";
        verifierOverride.setProperty("DB_URL", verifierUrl);
        verifierOverride.setProperty("spring.datasource.url", verifierUrl);
        assertValidationFailure(verifierOverride, message);

        MockEnvironment hikariUrl = safeEnvironment();
        hikariUrl.setProperty(
                "spring.datasource.hikari.jdbc-url",
                "jdbc:postgresql://db.example/salaryai?sslmode=disable");
        assertValidationFailure(
                hikariUrl,
                "spring.datasource.hikari.jdbc-url must not be set");

        MockEnvironment dataSourceSsl = safeEnvironment();
        dataSourceSsl.setProperty(
                "spring.datasource.hikari.data-source-properties.ssl",
                "false");
        assertValidationFailure(
                dataSourceSsl,
                "spring.datasource.hikari.data-source-properties.ssl "
                        + "must not be set");

        MockEnvironment dataSourceVerifier = safeEnvironment();
        dataSourceVerifier.setProperty(
                "spring.datasource.hikari.data-source-properties.sslhostnameverifier",
                "org.postgresql.ssl.NonValidatingFactory");
        assertValidationFailure(
                dataSourceVerifier,
                "spring.datasource.hikari.data-source-properties."
                        + "sslhostnameverifier must not be set");
    }

    @Test
    void rejectsMissingOrUnsafeTrustedProxyConfiguration() {
        MockEnvironment missingCidrs = safeEnvironment();
        missingCidrs.setProperty(
                "salaryai.security.trusted-proxy-cidrs", "");
        assertValidationFailure(
                missingCidrs,
                "salaryai.security.trusted-proxy-cidrs is required");

        MockEnvironment wildcard = safeEnvironment();
        wildcard.setProperty(
                "salaryai.security.trusted-proxy-cidrs", "0.0.0.0/0");
        assertValidationFailure(
                wildcard,
                "salaryai.security.trusted-proxy-cidrs must not trust every address");

        MockEnvironment invalid = safeEnvironment();
        invalid.setProperty(
                "salaryai.security.trusted-proxy-cidrs", "not-a-cidr");
        assertValidationFailure(
                invalid,
                "salaryai.security.trusted-proxy-cidrs contains an invalid CIDR");

        MockEnvironment noHops = safeEnvironment();
        noHops.setProperty("salaryai.security.trusted-proxy-hops", "0");
        assertValidationFailure(
                noHops,
                "salaryai.security.trusted-proxy-hops must be at least 1");

        MockEnvironment tooManyHops = safeEnvironment();
        tooManyHops.setProperty("salaryai.security.trusted-proxy-hops", "6");
        assertValidationFailure(
                tooManyHops,
                "salaryai.security.trusted-proxy-hops must be at most 5");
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
        assertThat(production.getProperty("server.forward-headers-strategy"))
                .isEqualTo("none");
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
        assertThat(production.getProperty("server.servlet.session.cookie.secure"))
                .isEqualTo("true");
        assertThat(production.getProperty("server.servlet.session.cookie.http-only"))
                .isEqualTo("true");
        assertThat(production.getProperty("server.servlet.session.cookie.same-site"))
                .isEqualTo("Lax");
        assertThat(production.getProperty(
                "spring.datasource.hikari.data-source-properties.sslmode"))
                .isEqualTo("${DB_SSLMODE:verify-full}");
        assertThat(production.getProperty(
                "spring.datasource.hikari.maximum-pool-size"))
                .isEqualTo("${DB_POOL_SIZE:10}");
        assertThat(production.getProperty("management.endpoint.health.show-details"))
                .isNull();

        List<String> baseProperties = Files.readAllLines(
                Path.of("src", "main", "resources", "application.properties"));
        assertThat(baseProperties)
                .contains("salaryai.admin-bootstrap.enabled=false")
                .contains("spring.jpa.hibernate.ddl-auto=none")
                .contains("salaryai.security.trusted-proxy-cidrs="
                        + "${TRUSTED_PROXY_CIDRS:}")
                .contains("management.endpoints.web.exposure.include=health")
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
