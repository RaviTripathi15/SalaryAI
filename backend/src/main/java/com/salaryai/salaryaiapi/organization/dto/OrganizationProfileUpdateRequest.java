package com.salaryai.salaryaiapi.organization.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Status is deliberately absent: it is owned by the platform approval flow. */
public record OrganizationProfileUpdateRequest(
        @NotBlank(message = "Organization name is required.")
        @Size(max = 150, message = "Invalid organization profile.")
        String name,

        @NotBlank(message = "Organization email is required.")
        @Email(message = "Invalid organization profile.")
        @Size(max = 255, message = "Invalid organization profile.")
        String email,

        @NotBlank(message = "Organization phone is required.")
        @Size(max = 20, message = "Invalid organization profile.")
        @Pattern(
                regexp = "^[0-9+()\\-\\s]{7,20}$",
                message = "Invalid organization profile.")
        String phone,

        @NotNull(message = "Version is required.")
        Long version) {
}
