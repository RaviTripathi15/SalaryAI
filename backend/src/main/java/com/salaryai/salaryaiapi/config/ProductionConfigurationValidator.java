package com.salaryai.salaryaiapi.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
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

    private static final List<String> VERBOSE_SQL_LOGGERS = List.of(
            "logging.level.org.hibernate.SQL",
            "logging.level.org.hibernate.orm.jdbc.bind",
            "logging.level.org.hibernate.type.descriptor.sql.BasicBinder");

    private static final Set<String> ALLOWED_SAME_SITE = Set.of("Lax", "Strict");
    private static final int MIN_HMAC_KEY_LENGTH = 32;
    private static final int MAX_TRUSTED_PROXY_HOPS = 5;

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
        requireValue("server.forward-headers-strategy", "none", errors);
        requireDisabledIfPresent(
                "spring.jpa.properties.hibernate.hbm2ddl.auto", errors);
        requireDisabledIfPresent(
                "spring.jpa.properties.hibernate.show_sql", errors);

        requireBoolean("spring.jpa.show-sql", false, errors);
        for (String logger : VERBOSE_SQL_LOGGERS) {
            requireNotVerbose(logger, errors);
        }

        DatabaseDeploymentContract.validate(environment, false, errors);

        requireBoolean("salaryai.security.csrf.cookie-secure", true, errors);
        requireBoolean("salaryai.security.csrf.cookie-http-only", true, errors);
        requireSameSite(errors);
        requireBoolean("server.servlet.session.cookie.secure", true, errors);
        requireBoolean("server.servlet.session.cookie.http-only", true, errors);
        requireValue("server.servlet.session.cookie.same-site", "Lax", errors);

        requireHmacKeyStrength(errors);
        requireValue(
                "salaryai.security.login-limiter.max-attempts", "10", errors);
        requirePositiveInteger(
                "salaryai.security.login-limiter.max-active-sources", errors);
        requireKeyIds(errors);
        requireDatabasePool(errors);
        requireTrustedProxyContract(errors);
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

    private void requireDatabasePool(List<String> errors) {
        int maximumPoolSize = requireIntegerAtLeast(
                "spring.datasource.hikari.maximum-pool-size", 1, errors);
        int minimumIdle = requireIntegerAtLeast(
                "spring.datasource.hikari.minimum-idle", 0, errors);
        requireIntegerAtLeast(
                "spring.datasource.hikari.connection-timeout", 250, errors);
        requireIntegerAtLeast(
                "spring.datasource.hikari.validation-timeout", 250, errors);
        int idleTimeout = requireIntegerAtLeast(
                "spring.datasource.hikari.idle-timeout", 10000, errors);
        int maxLifetime = requireIntegerAtLeast(
                "spring.datasource.hikari.max-lifetime", 30000, errors);
        int keepaliveTime = requireIntegerAtLeast(
                "spring.datasource.hikari.keepalive-time", 30000, errors);

        if (maximumPoolSize > 0
                && minimumIdle >= 0
                && minimumIdle > maximumPoolSize) {
            errors.add("spring.datasource.hikari.minimum-idle must not exceed "
                    + "spring.datasource.hikari.maximum-pool-size");
        }
        if (idleTimeout > 0 && maxLifetime > 0 && maxLifetime <= idleTimeout) {
            errors.add("spring.datasource.hikari.max-lifetime must be greater than "
                    + "spring.datasource.hikari.idle-timeout");
        }
        if (keepaliveTime > 0 && maxLifetime > 0 && keepaliveTime >= maxLifetime) {
            errors.add("spring.datasource.hikari.keepalive-time must be less than "
                    + "spring.datasource.hikari.max-lifetime");
        }
    }

    private void requireSecureDatabaseTransport(List<String> errors) {
        String sslMode = trimToNull(environment.getProperty(
                "spring.datasource.hikari.data-source-properties.sslmode"));
        String normalizedSslMode =
                sslMode == null ? "" : sslMode.toLowerCase(Locale.ROOT);

        if (!SECURE_DATABASE_SSL_MODES.contains(normalizedSslMode)) {
            errors.add("spring.datasource.hikari.data-source-properties.sslmode "
                    + "must be verify-full or verify-ca");
        }

        for (String property : List.of(
                "spring.datasource.hikari.jdbc-url",
                "spring.datasource.hikari.data-source",
                "spring.datasource.hikari.data-source-class-name",
                "spring.datasource.hikari.driver-class-name")) {
            if (hasText(environment.getProperty(property))) {
                errors.add(property + " must not be set; use DB_URL");
            }
        }

        // data-source-properties is a raw map, so alternate TLS keys could
        // bypass the validated sslmode value. Only sslmode may be present.
        for (String key : List.of(
                "ssl", "sslfactory", "sslhostnameverifier", "sslnegotiation",
                "sslrootcert", "sslcert", "sslkey", "sslpassword")) {
            String property =
                    "spring.datasource.hikari.data-source-properties." + key;
            if (hasText(environment.getProperty(property))) {
                errors.add(property + " must not be set; configure TLS only "
                        + "through DB_SSLMODE");
            }
        }

        String url = trimToNull(environment.getProperty("spring.datasource.url"));
        if (url == null) {
            return;
        }

        // TLS is configured exclusively through DB_SSLMODE and the JVM trust
        // store. Any ssl* query parameter is rejected outright: pgjdbc applies
        // the last duplicate value, and parameters such as sslfactory or
        // sslhostnameverifier could otherwise bypass server authentication.
        if (hasQueryParameterPrefix(url, "ssl")) {
            errors.add("spring.datasource.url must not set ssl parameters; "
                    + "configure TLS only through DB_SSLMODE");
        }
    }

    private void requireTrustedProxyContract(List<String> errors) {
        String cidrs = trimToNull(
                environment.getProperty("salaryai.security.trusted-proxy-cidrs"));
        if (cidrs == null) {
            errors.add("salaryai.security.trusted-proxy-cidrs is required");
        } else {
            for (String value : cidrs.split(",")) {
                String cidr = value.trim();
                if (cidr.isEmpty()) {
                    errors.add("salaryai.security.trusted-proxy-cidrs must not "
                            + "contain empty entries");
                    break;
                }
                if (hasZeroPrefix(cidr)) {
                    errors.add("salaryai.security.trusted-proxy-cidrs must not "
                            + "trust every address");
                    break;
                }
                try {
                    new IpAddressMatcher(cidr);
                } catch (RuntimeException exception) {
                    errors.add("salaryai.security.trusted-proxy-cidrs contains an "
                            + "invalid CIDR");
                    break;
                }
            }
        }

        int hops = requireIntegerAtLeast(
                "salaryai.security.trusted-proxy-hops", 1, errors);
        if (hops > MAX_TRUSTED_PROXY_HOPS) {
            errors.add("salaryai.security.trusted-proxy-hops must be at most "
                    + MAX_TRUSTED_PROXY_HOPS);
        }
    }

    private int requireIntegerAtLeast(
            String property, int minimum, List<String> errors) {
        String value = trimToNull(environment.getProperty(property));
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum) {
                errors.add(property + " must be at least " + minimum);
                return -1;
            }
            return parsed;
        } catch (NumberFormatException exception) {
            errors.add(property + " must be an integer");
            return -1;
        }
    }

    private static boolean hasZeroPrefix(String cidr) {
        int slash = cidr.lastIndexOf('/');
        if (slash < 1 || slash == cidr.length() - 1) {
            return false;
        }
        try {
            return Integer.parseInt(cidr.substring(slash + 1).trim()) == 0;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private static boolean hasQueryParameterPrefix(String url, String prefix) {
        int queryStart = url.indexOf('?');
        if (queryStart < 0 || queryStart == url.length() - 1) {
            return false;
        }

        String normalizedPrefix = prefix.toLowerCase(Locale.ROOT);
        for (String pair : url.substring(queryStart + 1).split("&")) {
            int separator = pair.indexOf('=');
            String rawKey = separator < 0 ? pair : pair.substring(0, separator);
            if (decode(rawKey).trim().toLowerCase(Locale.ROOT)
                    .startsWith(normalizedPrefix)) {
                return true;
            }
        }
        return false;
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            return value;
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
