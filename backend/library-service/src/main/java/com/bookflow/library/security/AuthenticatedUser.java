package com.bookflow.library.security;

import java.util.Set;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        Set<String> roles
) {
    public boolean isAdmin() {
        return roles.contains("ADMIN") || roles.contains("ROLE_ADMIN");
    }
}
