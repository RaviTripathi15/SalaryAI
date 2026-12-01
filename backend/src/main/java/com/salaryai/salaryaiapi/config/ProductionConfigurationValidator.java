package com.salaryai.salaryaiapi.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fail-fast guard for the production profile.
 *
 * <p>Only property names and expected values appear in error messages; no
 * environment-variable values, passwords or connection details are logged.</p>
 */
@Component
@Profile("prod")
public class ProductionConfigurationValidator implements InitializingBean {

    private static final List<String> REQUIRED_ENVIRONMENT_VARIABLES =
            List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD");

    private static final List<String> VERBOSE_SQL_LOGGERS = List.of(
            "logging.level.org.hibernate.SQL",
            "logging.level.org.hibernate.orm.jdbc.bind",
            "logging.level.org.hibernate.type.descriptor.sql.BasicBinder");

    private static final Set<String> ALLOWED_SAME_SITE = Set.of("Lax", "Strict");
    private static final int MIN_HMAC_KEY_LENGTH = 32;

    private final Environment environment;

    public ProductionConfigurationValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> errors = new ArrayList<>();

        requireBoolean("spring.flyway.enabled", true, errors);
        requireBoolean("spring.flyway.baseline-on-migrate", false, errors);
        requireBoolean("spring.flyway.validate-on-migrate", true, errors);

        requireValue("spring.jpa.hibernate.ddl-auto", "validate", errors);
        requireDisabledIfPresent(
                "spring.jpa.properties.hibernate.hbm2ddl.auto", errors);
        requireDisabledIfPresent(
                "spring.jpa.properties.hibernate.show_sql", errors);

        requireBoolean("spring.jpa.show-sql", false, errors);
        for (String logger : VERBOSE_SQL_LOGGERS) {
            requireNotVerbose(logger, errors);
        }

        for (String variable : REQUIRED_ENVIRONMENT_VARIABLES) {
            if (!hasText(environment.getProperty(variable))) {
                errors.add("required environment variable is missing: " + variable);
            }
        }
        requireEffectiveBinding("spring.datasource.url", "DB_URL", errors);
        requireEffectiveBinding("spring.datasource.username", "DB_USERNAME", errors);
        requireEffectiveBinding("spring.datasource.password", "DB_PASSWORD", errors);

        requireBoolean("salaryai.security.csrf.cookie-secure", true, errors);
        requireBoolean("salaryai.security.csrf.cookie-http-only", true, errors);
        requireSameSite(errors);

        requireHmacKeyStrength(errors);
        requireValue(
                "salaryai.security.login-limiter.max-attempts", "10", errors);
        requirePositiveInteger(
                "salaryai.security.login-limiter.max-active-sources", errors);
        requireKeyIds(errors);
        requireBootstrapConfiguration(errors);

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Unsafe production configuration: " + String.join("; ", errors));
        }
    }

    private void requireBoolean(
            String property, boolean expected, List<String> errors) {
        String value = environment.getProperty(property);
        if (value == null
                || !value.trim().equalsIgnoreCase(Boolean.toString(expected))) {
            errors.add(property + " must be " + expected);
        }
    }

    private void requireValue(
            String property, String expected, List<String> errors) {
        String value = environment.getProperty(property);
        if (value == null || !value.trim().equalsIgnoreCase(expected)) {
            errors.add(property + " must be " + expected);
        }
    }

    private void requireDisabledIfPresent(String property, List<String> errors) {
        String value = environment.getProperty(property);
        if (value != null && !"false".equalsIgnoreCase(value.trim())) {
            errors.add(property + " must not be enabled");
        }
    }

    private void requireNotVerbose(String property, List<String> errors) {
        String value = environment.getProperty(property);
        if (value != null) {
            String normalized = value.trim().toUpperCase(Locale.ROOT);
            if (normalized.equals("TRACE")
                    || normalized.equals("DEBUG")
                    || normalized.equals("INFO")) {
                errors.add(property + " must not enable SQL logging");
            }
        }
    }

    private void requireEffectiveBinding(
            String property, String environmentVariable, List<String> errors) {
        String effective = environment.getProperty(property);
        String source = environment.getProperty(environmentVariable);
        if (!hasText(effective)
                || !hasText(source)
                || !effective.equals(source)) {
            errors.add(property + " must resolve from " + environmentVariable);
        }
    }

    private void requirePresent(String property, String errorText, List<String> errors) {
        if (!hasText(environment.getProperty(property))) {
            errors.add(errorText + " is required");
        }
    }

    private void requirePositiveInteger(String property, List<String> errors) {
        String value = trimToNull(environment.getProperty(property));
        try {
            if (Integer.parseInt(value) <= 0) {
                errors.add(property + " must be positive");
            }
        } catch (NumberFormatException exception) {
            errors.add(property + " must be an integer");
        }
    }

    private void requireSameSite(List<String> errors) {
        String value = environment.getProperty("salaryai.security.csrf.same-site");
        if (value == null || !ALLOWED_SAME_SITE.contains(value.trim())) {
            errors.add("salaryai.security.csrf.same-site must be Lax or Strict");
        }
    }

    private void requireHmacKeyStrength(List<String> errors) {
        String current = trimToNull(
                environment.getProperty("salaryai.security.login-limiter.hmac-key"));
        if (current == null) {
            errors.add("salaryai.security.login-limiter.hmac-key is required");
        } else if (current.length() < MIN_HMAC_KEY_LENGTH) {
            errors.add("salaryai.security.login-limiter.hmac-key must be at least "
                    + MIN_HMAC_KEY_LENGTH + " characters");
        }

        String previous = trimToNull(
                environment.getProperty("salaryai.security.login-limiter.previous-hmac-key"));
        if (previous != null && previous.length() < MIN_HMAC_KEY_LENGTH) {
            errors.add("salaryai.security.login-limiter.previous-hmac-key must be at least "
                    + MIN_HMAC_KEY_LENGTH + " characters");
        }
    }

    private void requireKeyIds(List<String> errors) {
        String current = trimToNull(
                environment.getProperty("salaryai.security.login-limiter.current-key-id"));
        String previous = trimToNull(
                environment.getProperty("salaryai.security.login-limiter.previous-key-id"));
        boolean previousKeyPresent = hasText(
                environment.getProperty("salaryai.security.login-limiter.previous-hmac-key"));

        if (current == null) {
            errors.add("salaryai.security.login-limiter.current-key-id is required");
        }
        if (previousKeyPresent && (previous == null
                || previous.equalsIgnoreCase(current))) {
            errors.add(
                    "salaryai.security.login-limiter.previous-key-id must be distinct when rotation is configured");
        }
    }

    private void requireBootstrapConfiguration(List<String> errors) {
        boolean enabled = Boolean.parseBoolean(
                trimToNull(environment.getProperty("salaryai.admin-bootstrap.enabled")));

        if (enabled) {
            requirePresent(
                    "salaryai.admin-bootstrap.email",
                    "salaryai.admin-bootstrap.email",
                    errors);
            requirePresent(
                    "salaryai.admin-bootstrap.password",
                    "salaryai.admin-bootstrap.password",
                    errors);
        }
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
