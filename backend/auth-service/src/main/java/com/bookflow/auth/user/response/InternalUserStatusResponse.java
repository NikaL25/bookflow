package com.bookflow.auth.user.response;

import java.util.UUID;

public record InternalUserStatusResponse(
        UUID userId,
        boolean enabled
) {
}
