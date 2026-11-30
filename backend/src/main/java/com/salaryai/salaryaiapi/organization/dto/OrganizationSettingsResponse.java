package com.salaryai.salaryaiapi.organization.dto;

import java.time.LocalDate;

/** Read-only composite view of organization settings and profile. */
public record OrganizationSettingsResponse(
        String attendanceTimeZoneId,
        String attendanceCalculationPolicy,
        LocalDate payrollLockThrough,
        String organizationStatus,
        OrganizationProfileResponse profile) {
}
