package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.admin.PlatformAdminSourceKeyGenerator;
import com.salaryai.salaryaiapi.admin.PlatformAdminSourceKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrganizationLoginAttemptGuardTest {

    @Mock
    private OrganizationLoginAttemptRepository repository;

    @Mock
    private PlatformAdminSourceKeyGenerator keyGenerator;

    @Test
    void delegatesAtomicAcquireWithCanonicalSourceAndPolicy() {
        PlatformAdminSourceKeys keys = keys();
        when(keyGenerator.forCanonicalSource("203.0.113.10")).thenReturn(keys);
        when(repository.acquire(eq(keys), eq(Duration.ofMinutes(5)), eq(10), eq(10000)))
                .thenReturn(true);

        OrganizationLoginAttemptGuard guard = guard(10, 10000);

        assertThat(guard.acquireSlot(" 203.0.113.10 ")).isTrue();
        verify(repository).acquire(keys, Duration.ofMinutes(5), 10, 10000);
    }

    @Test
    void databaseFailureFailsClosed() {
        PlatformAdminSourceKeys keys = keys();
        when(keyGenerator.forCanonicalSource(any())).thenReturn(keys);
        when(repository.acquire(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new DataAccessResourceFailureException(
                        "limiter storage unavailable"));

        OrganizationLoginAttemptGuard guard = guard(10, 10000);

        assertThatThrownBy(() -> guard.acquireSlot("203.0.113.10"))
                .isInstanceOf(OrganizationLoginAttemptGuard
                        .LoginLimiterUnavailableException.class)
                .hasMessageNotContaining("limiter storage unavailable");
    }

    @Test
    void cleanupFailureFailsClosed() {
        when(repository.cleanup(Duration.ofMinutes(5)))
                .thenThrow(new DataAccessResourceFailureException("cleanup failed"));

        OrganizationLoginAttemptGuard guard = guard(10, 10000);

        assertThatThrownBy(guard::cleanup)
                .isInstanceOf(OrganizationLoginAttemptGuard
                        .LoginLimiterUnavailableException.class)
                .hasMessageNotContaining("cleanup failed");
    }

    @Test
    void rejectsOutOfRangePolicyConfiguration() {
        assertThatThrownBy(() -> guard(0, 10000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> guard(101, 10000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> guard(10, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private OrganizationLoginAttemptGuard guard(int maxAttempts, int maxSources) {
        return new OrganizationLoginAttemptGuard(
                repository, keyGenerator, maxAttempts, maxSources);
    }

    private static PlatformAdminSourceKeys keys() {
        byte[] hmac = new byte[32];
        return new PlatformAdminSourceKeys("current", hmac, null, null);
    }
}
