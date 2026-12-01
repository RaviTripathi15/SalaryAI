package com.salaryai.salaryaiapi.admin;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class PlatformAdminService {

    private static final long SETUP_LOCK_KEY = 738291L;

    private final PlatformAdminRepository platformAdminRepository;
    private final PlatformAdminBootstrapStateRepository bootstrapStateRepository;
    private final PasswordEncoder passwordEncoder;

    public PlatformAdminService(
            PlatformAdminRepository platformAdminRepository,
            PlatformAdminBootstrapStateRepository bootstrapStateRepository,
            PasswordEncoder passwordEncoder) {

        this.platformAdminRepository = platformAdminRepository;
        this.bootstrapStateRepository = bootstrapStateRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public boolean adminAlreadyExists() {
        return platformAdminRepository.count() > 0;
    }

    @Transactional(readOnly = true)
    public boolean emailAlreadyExists(String email) {
        return platformAdminRepository.existsByEmail(email);
    }

    /**
     * Creates the sole platform administrator. The PostgreSQL transaction-scoped
     * advisory lock and the singleton state-row lock serialise concurrent
     * deployment instances. The AFTER INSERT trigger in V8 owns the durable
     * consumed-state transition; this method verifies it before commit. This
     * method is only called by deployment-time bootstrap code, never by an HTTP
     * endpoint.
     */
    @Transactional
    public PlatformAdmin createInitialAdmin(
            String email,
            String rawPassword) {

        String normalizedEmail = normalizeEmail(email);

        platformAdminRepository.acquireSetupLock(SETUP_LOCK_KEY);

        PlatformAdminBootstrapState state = bootstrapStateRepository
                .findForUpdate()
                .orElseThrow(BootstrapStateMissingException::new);

        if (state.isConsumed()) {
            throw new SetupAlreadyCompletedException();
        }

        if (platformAdminRepository.count() > 0) {
            throw new SetupAlreadyCompletedException();
        }

        if (platformAdminRepository.existsByEmail(normalizedEmail)) {
            throw new DuplicateBootstrapAdminEmailException();
        }

        String passwordHash = passwordEncoder.encode(rawPassword);

        PlatformAdmin admin = platformAdminRepository.save(
                new PlatformAdmin(normalizedEmail, passwordHash));

        if (!bootstrapStateRepository.findConsumed()) {
            throw new BootstrapStateMissingException();
        }

        return admin;
    }

    private static String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public static class SetupAlreadyCompletedException extends IllegalStateException {
        public SetupAlreadyCompletedException() {
            super("Platform Administrator bootstrap has already been completed.");
        }
    }

    public static class DuplicateBootstrapAdminEmailException
            extends IllegalArgumentException {

        public DuplicateBootstrapAdminEmailException() {
            super("The configured bootstrap email is already in use.");
        }
    }

    public static class BootstrapStateMissingException extends IllegalStateException {
        public BootstrapStateMissingException() {
            super("Platform Administrator bootstrap state is unavailable.");
        }
    }
}
