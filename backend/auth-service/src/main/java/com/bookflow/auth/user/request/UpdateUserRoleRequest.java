package com.bookflow.auth.user.request;

import com.bookflow.auth.role.entity.RoleName;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

public record UpdateUserRoleRequest(
        @NotEmpty(message = "At least one role must be specified")
        Set<RoleName> roles
) {
}
