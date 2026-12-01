package com.salaryai.salaryaiapi.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deployment-controlled, one-time platform-administrator bootstrap.
 *
 * <p>This is intentionally not an HTTP endpoint. The only way to create the
 * initial administrator is to supply deployment-local configuration before the
 * first start. After the durable bootstrap state is consumed, retained
 * credentials fail startup closed. Passwords are never logged.</p>
 */
@Component
public class PlatformAdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(PlatformAdminBootstrapRunner.class);

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int MAX_PASSWORD_LENGTH = 72;
    private static final int MAX_EMAIL_LENGTH = 255;

    private final PlatformAdminService platformAdminService;
    private final boolean enabled;
    private final String email;
    private final String password;

    public PlatformAdminBootstrapRunner(
            PlatformAdminService platformAdminService,
            @Value("${salaryai.admin-bootstrap.enabled:false}") boolean enabled,
            @Value("${salaryai.admin-bootstrap.email:}") String email,
            @Value("${salaryai.admin-bootstrap.password:}") String password) {

        this.platformAdminService = platformAdminService;
        this.enabled = enabled;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            if (hasText(email) || hasText(password)) {
                log.warn("security_event=PLATFORM_ADMIN_BOOTSTRAP_DISABLED "
                        + "reason=credential-properties-ignored");
            } else {
                log.debug("security_event=PLATFORM_ADMIN_BOOTSTRAP_DISABLED");
            }
            return;
        }

        String normalizedEmail = requireValidEmail(email);
        requireValidPassword(password);

        try {
            PlatformAdmin admin =
                    platformAdminService.createInitialAdmin(
                            normalizedEmail, password);

            log.info(
                    "security_event=PLATFORM_ADMIN_BOOTSTRAP_CREATED "
                            + "adminId={} adminEmail={}",
                    admin.getId(),
                    admin.getEmail());
        } catch (PlatformAdminService.SetupAlreadyCompletedException e) {
            throw new IllegalStateException(
                    "Platform-admin bootstrap credentials are still configured "
                            + "after bootstrap consumption; remove them.",
                    e);
        }
    }

    private static String requireValidEmail(String value) {
        if (value == null) {
            throw new IllegalStateException(
                    "Platform-admin bootstrap email configuration is required.");
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);

        if (normalized.isBlank()
                || normalized.length() > MAX_EMAIL_LENGTH
                || !EMAIL_PATTERN.matcher(normalized).matches()) {

            throw new IllegalStateException(
                    "Platform-admin bootstrap email configuration is invalid.");
        }

        return normalized;
    }

    private static void requireValidPassword(String value) {
        if (value == null
                || value.length() < MIN_PASSWORD_LENGTH
                || value.length() > MAX_PASSWORD_LENGTH) {

            throw new IllegalStateException(
                    "Platform-admin bootstrap password configuration is invalid.");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
