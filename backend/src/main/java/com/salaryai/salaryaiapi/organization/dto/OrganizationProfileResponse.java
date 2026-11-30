package com.salaryai.salaryaiapi.organization.dto;

/** Safe organization profile view. Never includes credentials or internal ids. */
public record OrganizationProfileResponse(
        String name,
        String email,
        String phone,
        String status,
        Long version) {
}
