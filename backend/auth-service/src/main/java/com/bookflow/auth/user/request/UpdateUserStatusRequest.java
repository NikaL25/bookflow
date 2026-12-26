package com.bookflow.auth.user.request;

import jakarta.validation.constraints.NotNull;

public record UpdateUserStatusRequest(
        @NotNull(message = "Enabled status is required")
        Boolean enabled
) {
}
