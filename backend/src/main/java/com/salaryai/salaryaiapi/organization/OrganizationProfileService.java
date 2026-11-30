package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.attendance.AttendanceSettings;
import com.salaryai.salaryaiapi.attendance.AttendanceSettingsRepository;
import com.salaryai.salaryaiapi.organization.dto.OrganizationProfileResponse;
import com.salaryai.salaryaiapi.organization.dto.OrganizationProfileUpdateRequest;
import com.salaryai.salaryaiapi.organization.dto.OrganizationSettingsResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read/write profile support and a strictly read-only settings view. */
@Service
@Transactional(readOnly = true)
public class OrganizationProfileService {

    private final OrganizationService organizationService;
    private final AttendanceSettingsRepository attendanceSettingsRepository;

    public OrganizationProfileService(
            OrganizationService organizationService,
            AttendanceSettingsRepository attendanceSettingsRepository) {

        this.organizationService = organizationService;
        this.attendanceSettingsRepository = attendanceSettingsRepository;
    }

    public OrganizationProfileResponse getProfile(Long organizationId) {
        return toResponse(organizationService.getProfileOrganization(organizationId));
    }

    @Transactional
    public OrganizationProfileResponse updateProfile(
            Long organizationId, OrganizationProfileUpdateRequest request) {

        if (request == null || request.version() == null) {
            throw new InvalidProfileException("Version is required.");
        }

        Organization updated = organizationService.updateOrganizationProfile(
                organizationId,
                request.name(),
                request.email(),
                request.phone(),
                request.version());

        return toResponse(updated);
    }

    public OrganizationSettingsResponse getSettings(Long organizationId) {
        Organization organization =
                organizationService.getSettingsOrganization(organizationId);
        AttendanceSettings settings =
                attendanceSettingsRepository.findByOrganizationId(organizationId).orElse(null);

        return new OrganizationSettingsResponse(
                settings == null ? null : settings.getTimeZoneId(),
                settings == null ? null : settings.getCalculationPolicy().name(),
                settings == null ? null : settings.getPayrollLockThrough(),
                organization.getStatus(),
                toResponse(organization));
    }

    private static OrganizationProfileResponse toResponse(Organization organization) {
        return new OrganizationProfileResponse(
                organization.getName(),
                organization.getEmail(),
                organization.getPhone(),
                organization.getStatus(),
                organization.getVersion() == null ? 0L : organization.getVersion());
    }

    public static class ProfileNotFoundException extends RuntimeException {
        public static final String MESSAGE = "Organization profile not found.";

        public ProfileNotFoundException() {
            super(MESSAGE);
        }
    }

    public static class StaleProfileVersionException extends RuntimeException {
        public static final String MESSAGE =
                "Organization profile changed. Reload it and try again.";

        public StaleProfileVersionException() {
            super(MESSAGE);
        }
    }

    public static class DuplicateProfileEmailException extends RuntimeException {
        public static final String MESSAGE =
                "Organization profile conflicts with an existing record.";

        public DuplicateProfileEmailException() {
            super(MESSAGE);
        }
    }

    public static class InvalidProfileException extends RuntimeException {
        public static final String MESSAGE = "Invalid organization profile.";

        public InvalidProfileException() {
            super(MESSAGE);
        }

        public InvalidProfileException(String message) {
            super(message);
        }
    }

    public static class UnauthorizedProfileAccessException extends RuntimeException {
        public static final String MESSAGE = "Invalid organization profile.";

        public UnauthorizedProfileAccessException() {
            super(MESSAGE);
        }
    }
}
