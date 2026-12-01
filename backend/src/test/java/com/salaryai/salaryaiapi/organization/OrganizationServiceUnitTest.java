package com.salaryai.salaryaiapi.organization;

import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Focused coverage for profile concurrency mapping without a database. */
class OrganizationServiceUnitTest {

    @Test
    void optimisticLockFailureIsReportedAsStaleProfileVersion() {
        OrganizationRepository repository = mock(OrganizationRepository.class);
        Organization organization = mock(Organization.class);
        when(organization.getVersion()).thenReturn(1L);
        when(organization.getEmail()).thenReturn("old@example.com");
        when(repository.findById(7L)).thenReturn(Optional.of(organization));
        when(repository.existsByEmailIgnoreCaseAndIdNot(anyString(), anyLong()))
                .thenReturn(false);
        when(repository.saveAndFlush(any(Organization.class)))
                .thenThrow(new OptimisticLockingFailureException("concurrent update"));

        OrganizationService service = new OrganizationService(
                repository, mock(PasswordEncoder.class));

        assertThatThrownBy(() -> service.updateOrganizationProfile(
                7L, "Renamed", "renamed@example.com", "5551234", 1L))
                .isInstanceOf(OrganizationProfileService.StaleProfileVersionException.class)
                .hasMessage(OrganizationProfileService.StaleProfileVersionException.MESSAGE);
    }
}
