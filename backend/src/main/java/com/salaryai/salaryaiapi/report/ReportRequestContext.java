package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.report.exception.UnauthorizedReportAccessException;
import org.springframework.security.core.Authentication;

/** Derives the tenant id exclusively from the authenticated organization session. */
public final class ReportRequestContext {

    private ReportRequestContext() {
    }

    public static Long organizationId(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof OrganizationPrincipal principal)
                || principal.getId() == null) {

            throw new UnauthorizedReportAccessException();
        }
        return principal.getId();
    }
}
