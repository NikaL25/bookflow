package com.bookflow.auth.authentication.response;

import com.bookflow.auth.user.response.UserResponse;

public record AuthenticationResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        UserResponse user
) {
    public static AuthenticationResponse bearer(String accessToken, long expiresInSeconds, UserResponse user) {
        return new AuthenticationResponse(accessToken, "Bearer", expiresInSeconds, user);
    }
}
