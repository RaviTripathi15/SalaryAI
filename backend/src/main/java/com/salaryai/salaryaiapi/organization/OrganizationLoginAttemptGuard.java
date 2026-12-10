package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.admin.ClientAddressNormalizer;
import com.salaryai.salaryaiapi.admin.PlatformAdminSourceKeyGenerator;
import com.salaryai.salaryaiapi.admin.PlatformAdminSourceKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/**
 * Shared PostgreSQL-backed fixed-window guard for organization login attempts.
 * It reuses the deployment HMAC key material but stores counters in a table and
 * advisory-lock namespace that are separate from the platform-admin limiter.
 */
@Component
public class OrganizationLoginAttemptGuard {

    static final int MAX_ATTEMPTS_PER_SOURCE = 10;
    static final Duration WINDOW = Duration.ofMinutes(5);
    static final int DEFAULT_MAX_ACTIVE_SOURCES = 10_000;

    private final OrganizationLoginAttemptRepository repository;
    private final PlatformAdminSourceKeyGenerator keyGenerator;
    private final int maxAttempts;
    private final int maxActiveSources;

    @Autowired
    public OrganizationLoginAttemptGuard(
            OrganizationLoginAttemptRepository repository,
            PlatformAdminSourceKeyGenerator keyGenerator,
            @Value("${salaryai.security.organization-login-limiter.max-attempts:10}")
            int maxAttempts,
            @Value("${salaryai.security.organization-login-limiter.max-active-sources:10000}")
            int maxActiveSources) {

        if (maxAttempts <= 0 || maxAttempts > 100) {
            throw new IllegalArgumentException(
                    "Organization login limiter max attempts must be between 1 and 100.");
        }
        if (maxActiveSources <= 0) {
            throw new IllegalArgumentException(
                    "Organization login limiter active-source cap must be positive.");
        }
        this.repository = repository;
        this.keyGenerator = keyGenerator;
        this.maxAttempts = maxAttempts;
        this.maxActiveSources = maxActiveSources;
    }

    OrganizationLoginAttemptGuard(
            OrganizationLoginAttemptRepository repository,
            PlatformAdminSourceKeyGenerator keyGenerator) {

        this(repository, keyGenerator,
                MAX_ATTEMPTS_PER_SOURCE, DEFAULT_MAX_ACTIVE_SOURCES);
    }

    @Transactional
    public boolean acquireSlot(String sourceAddress) {
        String canonicalSource = ClientAddressNormalizer.normalize(sourceAddress);
        PlatformAdminSourceKeys keys = keyGenerator.forCanonicalSource(canonicalSource);

        try {
            return repository.acquire(keys, WINDOW, maxAttempts, maxActiveSources);
        } catch (RuntimeException exception) {
            throw new LoginLimiterUnavailableException(exception);
        }
    }

    @Transactional
    public long cleanup() {
        try {
            return repository.cleanup(WINDOW);
        } catch (RuntimeException exception) {
            throw new LoginLimiterUnavailableException(exception);
        }
    }

    public static class LoginLimiterUnavailableException extends RuntimeException {
        public LoginLimiterUnavailableException(Throwable cause) {
            super("Organization login limiter is unavailable.", cause);
        }
    }
}
