package com.bookflow.auth.user.request;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserProfilePatchRequest(
        @Size(min = 1, max = 100, message = "First name must be between 1 and 100 characters")
        String firstName,

        @Size(min = 1, max = 100, message = "Last name must be between 1 and 100 characters")
        String lastName,

        @Size(max = 30, message = "Phone number must not exceed 30 characters")
        @Pattern(regexp = "^$|^[+0-9()\\-\\s]{7,30}$", message = "Phone number format is invalid")
        String phoneNumber
) {
}
