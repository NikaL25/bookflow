package com.bookflow.auth.token.dto;

import com.bookflow.auth.user.entity.User;

import java.util.UUID;

public record IssuedRefreshToken(
        UUID tokenId,
        String rawToken,
        long expiresInSeconds,
        User user
) {
}
