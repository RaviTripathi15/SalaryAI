package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.admin.PlatformAdminSourceKeys;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrganizationLoginAttemptRepositoryTest {

    @Mock
    private EntityManager entityManager;

    @Mock
    private Query query;

    @Test
    void acquirePassesAllPolicyParametersToTheAtomicDatabaseFunction() {
        PlatformAdminSourceKeys keys = new PlatformAdminSourceKeys(
                "current", new byte[32], "previous", new byte[32]);
        when(entityManager.createNativeQuery(org.mockito.ArgumentMatchers.contains(
                "organization_login_acquire"))).thenReturn(query);
        when(query.getSingleResult()).thenReturn(Boolean.TRUE);

        OrganizationLoginAttemptRepository repository =
                new OrganizationLoginAttemptRepository();
        repository.entityManager = entityManager;

        assertThat(repository.acquire(keys, Duration.ofMinutes(5), 10, 10000)).isTrue();

        verify(query).setParameter("currentKeyId", "current");
        verify(query).setParameter("previousKeyId", "previous");
        verify(query).setParameter("windowSeconds", 300);
        verify(query).setParameter("maxAttempts", 10);
        verify(query).setParameter("maxSources", 10000);
    }

    @Test
    void cleanupUsesTheDatabaseCleanupFunction() {
        when(entityManager.createNativeQuery(org.mockito.ArgumentMatchers.contains(
                "organization_login_cleanup"))).thenReturn(query);
        when(query.getSingleResult()).thenReturn(4L);

        OrganizationLoginAttemptRepository repository =
                new OrganizationLoginAttemptRepository();
        repository.entityManager = entityManager;

        assertThat(repository.cleanup(Duration.ofMinutes(5))).isEqualTo(4L);
        verify(query).setParameter("windowSeconds", 300);
    }
}
