package com.bookflow.auth.user.response;

public record UserStatsResponse(
        long totalUsers,
        long activeUsers,
        long blockedUsers
) {
}
