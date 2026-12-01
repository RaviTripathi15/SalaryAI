
package com.salaryai.salaryaiapi.organization;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.salaryai.salaryaiapi.attendance.AttendanceDomainSupport;
import com.salaryai.salaryaiapi.attendance.AuditAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final PasswordEncoder passwordEncoder;
    private final AttendanceDomainSupport auditSupport;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            PasswordEncoder passwordEncoder) {
        this(organizationRepository, passwordEncoder, null);
    }

    @Autowired
    public OrganizationService(
            OrganizationRepository organizationRepository,
            PasswordEncoder passwordEncoder,
            AttendanceDomainSupport auditSupport) {
        this.organizationRepository = organizationRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditSupport = auditSupport;
    }

    @Transactional(readOnly = true)
    public boolean emailAlreadyExists(String email) {
        return organizationRepository.existsByEmailIgnoreCase(
                normalizeEmail(email));
    }

    @Transactional
    public Organization registerOrganization(
            String name,
            String email,
            String phone,
            String rawPassword) {

        String normalizedName = normalizeName(name);
        String normalizedEmail = normalizeEmail(email);

        if (organizationRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalArgumentException(
                    "An organization with this email already exists.");
        }

        String hashedPassword = passwordEncoder.encode(rawPassword);

        Organization organization = new Organization(
                normalizedName,
                normalizedEmail,
                phone,
                hashedPassword);

        return organizationRepository.save(organization);
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeName(String name) {
        return name == null ? null : name.trim();
    }

    @Transactional(readOnly = true)
public java.util.List<Organization> getPendingOrganizations() {
    return organizationRepository.findByStatus("PENDING");
}

@Transactional(readOnly = true)
public List<Organization> getOrganizationsByStatus(String status) {
    if (!List.of("PENDING", "APPROVED", "REJECTED").contains(status)) {
        throw new IllegalArgumentException("Invalid organization status.");
    }

    return organizationRepository.findByStatus(status);
}

@Transactional
public Organization updateOrganizationStatus(Long id, String status) {
    Organization organization = organizationRepository.findById(id)
            .orElseThrow(() ->
                    new IllegalArgumentException("Organization not found."));

    if (!organization.getStatus().equals("PENDING")) {
        throw new IllegalStateException(
                "Only pending organizations can be reviewed.");
    }

    if (!status.equals("APPROVED") && !status.equals("REJECTED")) {
        throw new IllegalArgumentException("Invalid organization status.");
    }

    organization.setStatus(status);
    Organization saved = organizationRepository.save(organization);
    audit(id, "ORGANIZATION", id, AuditAction.ORGANIZATION_STATUS_CHANGED,
            "platform-admin", "Organization status changed to " + status + ".");
    return saved;
}

@Transactional(readOnly = true)
public Organization getProfileOrganization(Long organizationId) {
    if (organizationId == null) {
        throw new OrganizationProfileService.ProfileNotFoundException();
    }
    return organizationRepository.findById(organizationId)
            .orElseThrow(OrganizationProfileService.ProfileNotFoundException::new);
}

@Transactional(readOnly = true)
public Organization getSettingsOrganization(Long organizationId) {
    return getProfileOrganization(organizationId);
}

@Transactional
public Organization updateOrganizationProfile(
        Long organizationId,
        String name,
        String email,
        String phone,
        Long version) {

    Organization organization = getProfileOrganization(organizationId);
    long currentVersion = organization.getVersion() == null ? 0L : organization.getVersion();
    if (version == null || version != currentVersion) {
        throw new OrganizationProfileService.StaleProfileVersionException();
    }

    String normalizedEmail = normalizeEmail(email);
    if (organizationRepository.existsByEmailIgnoreCaseAndIdNot(
            normalizedEmail, organizationId)) {
        throw new OrganizationProfileService.DuplicateProfileEmailException();
    }

    organization.setName(normalizeName(name));
    organization.setEmail(normalizedEmail);
    organization.setPhone(phone == null ? null : phone.trim());
    try {
        // Flush so the @Version increment is visible in the API response and
        // the database version check closes the read/update race window.
        Organization saved = organizationRepository.saveAndFlush(organization);
        audit(organizationId, "ORGANIZATION", organizationId,
                AuditAction.ORGANIZATION_PROFILE_UPDATED, currentActor(),
                "Organization profile updated.");
        return saved;
    } catch (OptimisticLockingFailureException e) {
        throw new OrganizationProfileService.StaleProfileVersionException();
    }
}

    private void audit(
            Long organizationId, String entityType, Long entityId,
            AuditAction action, String actor, String detail) {

        if (auditSupport == null) {
            return;
        }
        auditSupport.audit(organizationId, entityType, entityId, action, actor, detail);
    }

    private static String currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof OrganizationPrincipal principal) {
            return principal.getEmail() == null ? principal.getName() : principal.getEmail();
        }
        return "organization-admin";
    }

@Transactional(readOnly = true)
public Map<String, Long> getOrganizationStatusCounts() {
    Map<String, Long> counts = new LinkedHashMap<>();

    // Start each status at zero, including statuses with no organizations.
    counts.put("PENDING", 0L);
    counts.put("APPROVED", 0L);
    counts.put("REJECTED", 0L);

    // Get the actual grouped counts from PostgreSQL through the repository.
    List<Map<String, Object>> results =
            organizationRepository.countOrganizationsByStatus();

    for (Map<String, Object> row : results) {
        String status = (String) row.get("status");
        long total = ((Number) row.get("total")).longValue();

        counts.put(status, total);
    }

    return counts;
}
}
