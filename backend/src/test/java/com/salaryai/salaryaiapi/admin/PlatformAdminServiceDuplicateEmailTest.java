package com.salaryai.salaryaiapi.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminServiceDuplicateEmailTest {

    private static final String SECRET = "Duplicate-Email-Test-Secret-9f3";

    @Mock
    private PlatformAdminRepository repository;

    @Mock
    private PlatformAdminBootstrapStateRepository stateRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    void duplicateEmailFailsSafelyWithoutEncodingOrSaving() {
        PlatformAdminBootstrapState unconsumed = mock(PlatformAdminBootstrapState.class);
        when(stateRepository.findForUpdate()).thenReturn(Optional.of(unconsumed));
        when(repository.count()).thenReturn(0L);
        when(repository.existsByEmail("admin@example.com")).thenReturn(true);

        PlatformAdminService service =
                new PlatformAdminService(repository, stateRepository, passwordEncoder);

        assertThatThrownBy(() -> service.createInitialAdmin(
                "  ADMIN@Example.COM  ", SECRET))
                .isInstanceOf(PlatformAdminService.DuplicateBootstrapAdminEmailException.class)
                .hasMessage("The configured bootstrap email is already in use.")
                .hasMessageNotContaining(SECRET)
                .hasMessageNotContaining("admin@example.com");

        InOrder order = inOrder(repository, stateRepository);
        order.verify(repository).acquireSetupLock(738291L);
        order.verify(stateRepository).findForUpdate();
        order.verify(repository).count();
        order.verify(repository).existsByEmail("admin@example.com");

        verify(repository, never()).save(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void consumedStatePreventsBootstrapBeforeAnyEmailLookup() {
        PlatformAdminBootstrapState consumed = mock(PlatformAdminBootstrapState.class);
        when(consumed.isConsumed()).thenReturn(true);
        when(stateRepository.findForUpdate()).thenReturn(Optional.of(consumed));

        PlatformAdminService service =
                new PlatformAdminService(repository, stateRepository, passwordEncoder);

        assertThatThrownBy(() -> service.createInitialAdmin("admin@example.com", SECRET))
                .isInstanceOf(PlatformAdminService.SetupAlreadyCompletedException.class)
                .hasMessageContaining("already been completed")
                .hasMessageNotContaining(SECRET);

        verify(repository).acquireSetupLock(738291L);
        verify(repository, never()).count();
        verify(repository, never()).existsByEmail(any());
        verify(repository, never()).save(any());
        verifyNoInteractions(passwordEncoder);
    }
}
