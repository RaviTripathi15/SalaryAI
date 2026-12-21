package com.salaryai.salaryaiapi.admin;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Service
public class PlatformAdminService {

    private static final long SETUP_LOCK_KEY = 738291L;
    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int MAX_PASSWORD_LENGTH = 72;
    private static final int MAX_PASSWORD_BYTES = 72;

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

    /**
     * Changes the password of an already authenticated platform administrator.
     * The administrator identity is supplied by the caller from the security
     * context; it is never read from a request body. The locked database row is
     * the authoritative source for the current password hash.
     */
    @Transactional
    public PasswordChangeResult changePassword(
            String adminEmail,
            String currentPassword,
            String newPassword) {

        String normalizedEmail = normalizeEmail(adminEmail);

        PlatformAdmin admin = platformAdminRepository
                .findByEmailForUpdate(normalizedEmail)
                .orElseThrow(InvalidCurrentPasswordException::new);

        if (currentPassword == null
                || !passwordEncoder.matches(
                        currentPassword, admin.getPasswordHash())) {

            throw new InvalidCurrentPasswordException();
        }

        if (newPassword != null && newPassword.equals(currentPassword)) {
            throw new ReusedPasswordException();
        }

        requireValidNewPassword(newPassword);

        String passwordHash = passwordEncoder.encode(newPassword);

        admin.setPasswordHash(passwordHash);
        platformAdminRepository.save(admin);

        return new PasswordChangeResult(admin.getId(), admin.getEmail());
    }

    private static void requireValidNewPassword(String newPassword) {
        if (newPassword == null
                || newPassword.length() < MIN_PASSWORD_LENGTH
                || newPassword.length() > MAX_PASSWORD_LENGTH) {

            throw new InvalidNewPasswordException(
                    "New password must be between 12 and 72 characters.");
        }

        if (newPassword.getBytes(StandardCharsets.UTF_8).length
                > MAX_PASSWORD_BYTES) {

            throw new InvalidNewPasswordException(
                    "New password must be at most 72 bytes in UTF-8.");
        }
    }

    private static String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public record PasswordChangeResult(Long adminId, String email) {
    }

    public static class InvalidCurrentPasswordException
            extends BadCredentialsException {

        public InvalidCurrentPasswordException() {
            super("Invalid email or password.");
        }
    }

    public static class InvalidNewPasswordException
            extends IllegalArgumentException {

        public InvalidNewPasswordException(String message) {
            super(message);
        }
    }

    public static class ReusedPasswordException
            extends IllegalArgumentException {

        public ReusedPasswordException() {
            super("New password must differ from the current password.");
        }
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
