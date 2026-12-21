package com.salaryai.salaryaiapi.admin;

import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Method;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminPasswordChangeServiceTest {

    private static final Long ADMIN_ID = 9L;
    private static final String EMAIL = "admin@example.com";
    private static final String CURRENT_PASSWORD = "Current-Password-9f3a";
    private static final String NEW_PASSWORD = "New-Password-7b2c";
    private static final String STORED_HASH = "stored-current-hash";
    private static final String NEW_HASH = "new-encoded-hash";

    @Mock
    private PlatformAdminRepository repository;

    @Mock
    private PlatformAdminBootstrapStateRepository stateRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    void successfulChangeLocksLoadsVerifiesEncodesAndSavesHash() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn(NEW_HASH);

        PlatformAdminService.PasswordChangeResult result = service().changePassword(
                EMAIL, CURRENT_PASSWORD, NEW_PASSWORD);

        assertThat(result).isEqualTo(
                new PlatformAdminService.PasswordChangeResult(ADMIN_ID, EMAIL));
        assertThat(result.toString())
                .doesNotContain(CURRENT_PASSWORD, NEW_PASSWORD, STORED_HASH, NEW_HASH);

        InOrder order = inOrder(repository, passwordEncoder, admin);
        order.verify(repository).findByEmailForUpdate(EMAIL);
        order.verify(passwordEncoder).matches(CURRENT_PASSWORD, STORED_HASH);
        order.verify(passwordEncoder).encode(NEW_PASSWORD);
        order.verify(admin).setPasswordHash(NEW_HASH);
        order.verify(repository).save(admin);
        verifyNoInteractions(stateRepository);
    }

    @Test
    void incorrectCurrentPasswordFailsGenericallyWithoutEncodingOrSaving() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(false);

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, NEW_PASSWORD))
                .isInstanceOf(BadCredentialsException.class)
                .isInstanceOf(PlatformAdminService.InvalidCurrentPasswordException.class)
                .hasMessage("Invalid email or password.")
                .hasMessageNotContaining(CURRENT_PASSWORD)
                .hasMessageNotContaining(NEW_PASSWORD)
                .hasMessageNotContaining(STORED_HASH);

        verify(passwordEncoder, never()).encode(anyString());
        verify(admin, never()).setPasswordHash(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void missingAdministratorHasSameGenericCredentialFailure() {
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, NEW_PASSWORD))
                .isInstanceOf(BadCredentialsException.class)
                .isInstanceOf(PlatformAdminService.InvalidCurrentPasswordException.class)
                .hasMessage("Invalid email or password.")
                .hasMessageNotContaining(CURRENT_PASSWORD)
                .hasMessageNotContaining(NEW_PASSWORD);

        verifyNoInteractions(passwordEncoder);
        verify(repository, never()).save(any());
    }

    @Test
    void newPasswordEqualToCurrentIsRejectedAfterCurrentPasswordVerification() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, CURRENT_PASSWORD))
                .isInstanceOf(PlatformAdminService.ReusedPasswordException.class)
                .hasMessage("New password must differ from the current password.")
                .hasMessageNotContaining(CURRENT_PASSWORD)
                .hasMessageNotContaining(STORED_HASH);

        verify(passwordEncoder).matches(CURRENT_PASSWORD, STORED_HASH);
        verify(passwordEncoder, never()).encode(anyString());
        verify(admin, never()).setPasswordHash(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void newPasswordLongerThan72CharactersIsRejected() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        String tooLong = "a".repeat(73);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, tooLong))
                .isInstanceOf(PlatformAdminService.InvalidNewPasswordException.class)
                .hasMessage("New password must be between 12 and 72 characters.")
                .hasMessageNotContaining(tooLong);

        verify(passwordEncoder, never()).encode(anyString());
        verify(admin, never()).setPasswordHash(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void newPasswordShorterThan12CharactersIsRejected() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        String tooShort = "short";
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, tooShort))
                .isInstanceOf(PlatformAdminService.InvalidNewPasswordException.class)
                .hasMessage("New password must be between 12 and 72 characters.")
                .hasMessageNotContaining(tooShort);

        verify(passwordEncoder, never()).encode(anyString());
        verify(admin, never()).setPasswordHash(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void newPasswordExactly72Utf8BytesIsAccepted() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        String boundaryPassword = "a".repeat(72);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(boundaryPassword)).thenReturn(NEW_HASH);

        PlatformAdminService.PasswordChangeResult result = service().changePassword(
                EMAIL, CURRENT_PASSWORD, boundaryPassword);

        assertThat(result.adminId()).isEqualTo(ADMIN_ID);
        verify(passwordEncoder).encode(boundaryPassword);
        verify(admin).setPasswordHash(NEW_HASH);
        verify(repository).save(admin);
    }

    @Test
    void multibytePasswordWithin72CharactersButOver72BytesIsRejected() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        String multibyte = "€".repeat(25); // 25 chars, 75 UTF-8 bytes.
        assertThat(multibyte.length()).isLessThanOrEqualTo(72);
        assertThat(multibyte.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isGreaterThan(72);

        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);

        assertThatThrownBy(() -> service().changePassword(
                EMAIL, CURRENT_PASSWORD, multibyte))
                .isInstanceOf(PlatformAdminService.InvalidNewPasswordException.class)
                .hasMessage("New password must be at most 72 bytes in UTF-8.")
                .hasMessageNotContaining(multibyte);

        verify(passwordEncoder, never()).encode(anyString());
        verify(admin, never()).setPasswordHash(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void legacyCurrentPasswordOver72BytesIsPassedToMatches() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        String legacyCurrent = "€".repeat(25); // 25 chars, 75 UTF-8 bytes.
        assertThat(legacyCurrent.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isGreaterThan(72);

        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(legacyCurrent, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn(NEW_HASH);

        PlatformAdminService.PasswordChangeResult result = service().changePassword(
                EMAIL, legacyCurrent, NEW_PASSWORD);

        assertThat(result.email()).isEqualTo(EMAIL);
        verify(passwordEncoder).matches(legacyCurrent, STORED_HASH);
        verify(passwordEncoder).encode(NEW_PASSWORD);
        verify(repository).save(admin);
    }

    @Test
    void administratorEmailIsNormalizedBeforeLockedLookup() {
        PlatformAdmin admin = adminWithStoredHash(STORED_HASH);
        when(repository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(CURRENT_PASSWORD, STORED_HASH)).thenReturn(true);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn(NEW_HASH);

        service().changePassword(
                "  ADMIN@Example.COM  ", CURRENT_PASSWORD, NEW_PASSWORD);

        verify(repository).findByEmailForUpdate(EMAIL);
    }

    @Test
    void repositoryFinderUsesPessimisticWriteLockAndReturnsOptional() throws Exception {
        Method method = PlatformAdminRepository.class.getMethod(
                "findByEmailForUpdate", String.class);

        assertThat(method.getReturnType()).isEqualTo(Optional.class);

        Lock lock = method.getAnnotation(Lock.class);
        assertThat(lock).isNotNull();
        assertThat(lock.value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);

        Query query = method.getAnnotation(Query.class);
        assertThat(query).isNotNull();
        assertThat(query.nativeQuery()).isFalse();
        assertThat(query.value()).contains("admin.email = :email");
    }

    private PlatformAdminService service() {
        return new PlatformAdminService(repository, stateRepository, passwordEncoder);
    }

    private PlatformAdmin adminWithStoredHash(String storedHash) {
        PlatformAdmin admin = mock(PlatformAdmin.class);
        lenient().when(admin.getPasswordHash()).thenReturn(storedHash);
        lenient().when(admin.getId()).thenReturn(ADMIN_ID);
        lenient().when(admin.getEmail()).thenReturn(EMAIL);
        return admin;
    }
}
