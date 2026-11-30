package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport;
import com.salaryai.salaryaiapi.attendance.AuditAction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Source-level audit checks for sensitive organization changes (no database required). */
@ExtendWith(MockitoExtension.class)
class OrganizationProfileAuditTest {

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AttendanceDomainSupport auditSupport;

    private OrganizationService organizationService;

    @BeforeEach
    void setUp() {
        organizationService = new OrganizationService(
                organizationRepository, passwordEncoder, auditSupport);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void profileUpdateWritesTenantScopedAuditRecord() {
        Long organizationId = 42L;
        Organization organization = mock(Organization.class);
        when(organization.getVersion()).thenReturn(1L);
        when(organizationRepository.findById(organizationId))
                .thenReturn(Optional.of(organization));
        when(organizationRepository.existsByEmailIgnoreCaseAndIdNot(
                "admin@example.com", organizationId)).thenReturn(false);
        when(organizationRepository.saveAndFlush(organization)).thenReturn(organization);
        SecurityContextHolder.getContext().setAuthentication(
                OrganizationLoginAuthenticationToken.authenticated(
                        new OrganizationPrincipal(organizationId, "Admin", "admin@example.com")));

        organizationService.updateOrganizationProfile(
                organizationId, "Acme", " admin@example.com ", "5550100", 1L);

        ArgumentCaptor<String> detail = ArgumentCaptor.forClass(String.class);
        verify(auditSupport).audit(
                eq(organizationId),
                eq("ORGANIZATION"),
                eq(organizationId),
                eq(AuditAction.ORGANIZATION_PROFILE_UPDATED),
                eq("admin@example.com"),
                detail.capture());
        assertThat(detail.getValue())
                .contains("profile")
                .doesNotContain("password", "hash", "secret", "token");
    }

    @Test
    void statusChangeWritesTenantScopedAuditRecord() {
        Long organizationId = 43L;
        Organization organization = mock(Organization.class);
        when(organizationRepository.findById(organizationId))
                .thenReturn(Optional.of(organization));
        when(organization.getStatus()).thenReturn("PENDING");
        when(organizationRepository.save(organization)).thenReturn(organization);

        organizationService.updateOrganizationStatus(organizationId, "APPROVED");

        verify(auditSupport).audit(
                eq(organizationId),
                eq("ORGANIZATION"),
                eq(organizationId),
                eq(AuditAction.ORGANIZATION_STATUS_CHANGED),
                eq("platform-admin"),
                eq("Organization status changed to APPROVED."));
    }
}
