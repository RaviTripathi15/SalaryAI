package com.salaryai.salaryaiapi.config;

import org.springframework.core.env.Environment;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shared fail-closed database contract for production and release migration.
 *
 * <p>The production and migration profiles must not be able to select a
 * different datasource or a different TLS path. Only property names appear in
 * errors; credential and URL values are never included.</p>
 */
final class DatabaseDeploymentContract {

    private static final List<String> REQUIRED_ENVIRONMENT_VARIABLES =
            List.of("DB_URL", "DB_USERNAME", "DB_PASSWORD");

    // "require" encrypts the connection but does not authenticate the server,
    // so it is not accepted for a production or release connection.
    private static final Set<String> SECURE_DATABASE_SSL_MODES =
            Set.of("verify-full", "verify-ca");

    private static final String HIKARI_DATA_SOURCE =
            "com.zaxxer.hikari.HikariDataSource";

    private static final PropertyName DATASOURCE_URL = new PropertyName(
            "spring.datasource.url", "SPRING_DATASOURCE_URL");
    private static final PropertyName DATASOURCE_USERNAME = new PropertyName(
            "spring.datasource.username", "SPRING_DATASOURCE_USERNAME");
    private static final PropertyName DATASOURCE_PASSWORD = new PropertyName(
            "spring.datasource.password", "SPRING_DATASOURCE_PASSWORD");
    private static final PropertyName DATASOURCE_TYPE = new PropertyName(
            "spring.datasource.type", "SPRING_DATASOURCE_TYPE");
    private static final PropertyName DATASOURCE_JNDI_NAME = new PropertyName(
            "spring.datasource.jndi-name", "SPRING_DATASOURCE_JNDI_NAME");
    private static final PropertyName SSL_MODE = new PropertyName(
            "spring.datasource.hikari.data-source-properties.sslmode",
            "SPRING_DATASOURCE_HIKARI_DATA_SOURCE_PROPERTIES_SSLMODE");

    private static final List<PropertyName> HIKARI_OVERRIDES = List.of(
            new PropertyName(
                    "spring.datasource.hikari.jdbc-url",
                    "SPRING_DATASOURCE_HIKARI_JDBC_URL"),
            new PropertyName(
                    "spring.datasource.hikari.data-source",
                    "SPRING_DATASOURCE_HIKARI_DATA_SOURCE"),
            new PropertyName(
                    "spring.datasource.hikari.data-source-class-name",
                    "SPRING_DATASOURCE_HIKARI_DATA_SOURCE_CLASS_NAME"),
            new PropertyName(
                    "spring.datasource.hikari.driver-class-name",
                    "SPRING_DATASOURCE_HIKARI_DRIVER_CLASS_NAME"));

    private static final List<PropertyName> TLS_DATA_SOURCE_PROPERTIES = List.of(
            tlsProperty("ssl"),
            tlsProperty("sslfactory"),
            tlsProperty("sslhostnameverifier"),
            tlsProperty("sslnegotiation"),
            tlsProperty("sslrootcert"),
            tlsProperty("sslcert"),
            tlsProperty("sslkey"),
            tlsProperty("sslpassword"));

    private DatabaseDeploymentContract() {
    }

    static void validate(
            Environment environment,
            boolean allowLocalInsecureDisable,
            List<String> errors) {

        requireRequiredBindings(environment, errors);
        requireSecureTransport(environment, allowLocalInsecureDisable, errors);
    }

    private static void requireRequiredBindings(
            Environment environment, List<String> errors) {

        for (String variable : REQUIRED_ENVIRONMENT_VARIABLES) {
            if (!hasText(environment.getProperty(variable))) {
                errors.add("required environment variable is missing: " + variable);
            }
        }

        requireEffectiveBinding(
                environment, DATASOURCE_URL, "DB_URL", errors);
        requireEffectiveBinding(
                environment, DATASOURCE_USERNAME, "DB_USERNAME", errors);
        requireEffectiveBinding(
                environment, DATASOURCE_PASSWORD, "DB_PASSWORD", errors);
    }

    private static void requireEffectiveBinding(
            Environment environment,
            PropertyName property,
            String environmentVariable,
            List<String> errors) {

        String effective = trimToNull(environment.getProperty(property.property()));
        String source = trimToNull(environment.getProperty(environmentVariable));
        if (effective == null || source == null || !effective.equals(source)) {
            errors.add(property.property() + " must resolve from " + environmentVariable);
        }

        // Actual environment variables also bind directly to the canonical
        // property. Reject a conflicting direct override so the check does not
        // depend on property-source precedence.
        String direct = trimToNull(
                environment.getProperty(property.environmentVariable()));
        if (direct != null && !direct.equals(source)) {
            errors.add(property.environmentVariable() + " must match "
                    + environmentVariable);
        }
    }

    private static void requireSecureTransport(
            Environment environment,
            boolean allowLocalInsecureDisable,
            List<String> errors) {

        List<String> sslModes = configuredValues(environment, SSL_MODE);
        boolean unsafeSslMode = sslModes.isEmpty();
        for (String value : sslModes) {
            String normalized = value.toLowerCase(Locale.ROOT);
            boolean secure = SECURE_DATABASE_SSL_MODES.contains(normalized);
            boolean localDisable = allowLocalInsecureDisable
                    && "disable".equals(normalized);
            if (!secure && !localDisable) {
                unsafeSslMode = true;
            }
        }
        if (unsafeSslMode) {
            errors.add(SSL_MODE.property() + " must be verify-full or verify-ca");
        }

        // A JNDI datasource or a non-Hikari datasource type would avoid the
        // Hikari TLS properties entirely. The simple class name must also be
        // rejected: Boot routes it through the generic datasource path.
        if (!configuredValues(environment, DATASOURCE_JNDI_NAME).isEmpty()) {
            errors.add(DATASOURCE_JNDI_NAME.property() + " must not be set; "
                    + "use DB_URL with Hikari");
        }
        for (String type : configuredValues(environment, DATASOURCE_TYPE)) {
            if (!HIKARI_DATA_SOURCE.equals(type)) {
                errors.add(DATASOURCE_TYPE.property() + " must be "
                        + HIKARI_DATA_SOURCE + " when set");
                break;
            }
        }

        for (PropertyName property : HIKARI_OVERRIDES) {
            if (!configuredValues(environment, property).isEmpty()) {
                errors.add(property.property() + " must not be set; use DB_URL");
            }
        }

        // data-source-properties is a raw map. Only the validated sslmode key
        // may be supplied; any other ssl* key could bypass server
        // authentication.
        for (PropertyName property : TLS_DATA_SOURCE_PROPERTIES) {
            if (!configuredValues(environment, property).isEmpty()) {
                errors.add(property.property() + " must not be set; configure "
                        + "TLS only through DB_SSLMODE");
            }
        }

        // TLS is configured exclusively through DB_SSLMODE and the JVM trust
        // store. Any ssl* query parameter is rejected outright: pgjdbc applies
        // the last duplicate value, and parameters such as sslfactory or
        // sslhostnameverifier could otherwise bypass server authentication.
        for (String url : configuredValues(environment, DATASOURCE_URL)) {
            if (hasQueryParameterPrefix(url, "ssl")) {
                errors.add(DATASOURCE_URL.property() + " must not set ssl "
                        + "parameters; configure TLS only through DB_SSLMODE");
                break;
            }
        }
    }

    private static PropertyName tlsProperty(String key) {
        return new PropertyName(
                "spring.datasource.hikari.data-source-properties." + key,
                "SPRING_DATASOURCE_HIKARI_DATA_SOURCE_PROPERTIES_"
                        + key.toUpperCase(Locale.ROOT));
    }

    private static List<String> configuredValues(
            Environment environment, PropertyName property) {

        List<String> values = new ArrayList<>(2);
        addIfPresent(values, environment.getProperty(property.property()));
        addIfPresent(values, environment.getProperty(property.environmentVariable()));
        return values;
    }

    private static void addIfPresent(List<String> values, String value) {
        String normalized = trimToNull(value);
        if (normalized != null && !values.contains(normalized)) {
            values.add(normalized);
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

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record PropertyName(String property, String environmentVariable) {
    }
}
