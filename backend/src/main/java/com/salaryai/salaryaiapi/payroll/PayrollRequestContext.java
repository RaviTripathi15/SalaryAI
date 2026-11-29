package com.salaryai.salaryaiapi.payroll;

import com.salaryai.salaryaiapi.organization.OrganizationPrincipal;
import com.salaryai.salaryaiapi.payroll.exception.UnauthorizedPayrollAccessException;
import org.springframework.security.core.Authentication;

/** Derives tenant identity and audit actor from the authenticated session only. */
public final class PayrollRequestContext {

    private PayrollRequestContext() {
    }

    public static Long organizationId(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof OrganizationPrincipal principal)
                || principal.getId() == null) {
            throw new UnauthorizedPayrollAccessException();
        }
        return principal.getId();
    }

    public static String actor(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof OrganizationPrincipal principal)) {
            throw new UnauthorizedPayrollAccessException();
        }
        return principal.getEmail() == null ? principal.getName() : principal.getEmail();
    }
}
