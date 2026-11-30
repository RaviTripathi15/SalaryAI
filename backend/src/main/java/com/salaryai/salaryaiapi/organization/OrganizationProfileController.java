package com.salaryai.salaryaiapi.organization;

import com.salaryai.salaryaiapi.organization.dto.OrganizationProfileResponse;
import com.salaryai.salaryaiapi.organization.dto.OrganizationProfileUpdateRequest;
import com.salaryai.salaryaiapi.organization.dto.OrganizationSettingsResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Thin controller; identity always comes from the authenticated principal. */
@RestController
@RequestMapping("/api/v1/organizations")
public class OrganizationProfileController {

    private final OrganizationProfileService profileService;

    public OrganizationProfileController(OrganizationProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/profile")
    public OrganizationProfileResponse profile(Authentication authentication) {
        return profileService.getProfile(organizationId(authentication));
    }

    @PutMapping("/profile")
    public OrganizationProfileResponse updateProfile(
            Authentication authentication,
            @Valid @RequestBody OrganizationProfileUpdateRequest request) {

        return profileService.updateProfile(organizationId(authentication), request);
    }

    @GetMapping("/settings")
    public OrganizationSettingsResponse settings(Authentication authentication) {
        return profileService.getSettings(organizationId(authentication));
    }

    private static Long organizationId(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal()
                        instanceof OrganizationPrincipal principal)
                || principal.getId() == null) {

            throw new OrganizationProfileService.UnauthorizedProfileAccessException();
        }
        return principal.getId();
    }
}
