package com.bookflow.library.common.client;

import com.bookflow.library.config.LibraryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

/**
 * Lightweight synchronous REST client targeting Auth Service's internal account-status endpoint.
 * Used exclusively during asynchronous reservation queue copy assignment to avoid assigning
 * physical copies to known blocked accounts. Never called during catalog browsing and never
 * accesses Auth Service database tables directly.
 */
@Slf4j
@Component
public class AuthServiceClient {

    public record InternalUserStatusResponse(UUID userId, boolean enabled) {
    }

    private final RestClient restClient;

    public AuthServiceClient(LibraryProperties libraryProperties) {
        LibraryProperties.AuthService cfg = libraryProperties.getAuthService();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(cfg.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(cfg.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .baseUrl(cfg.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * Checks whether a user account is currently enabled.
     * Fail-safe policy: if Auth Service is temporarily unreachable, logs a warning and returns true
     * so book returns and expiration processing remain resilient without hard cross-service outages.
     */
    public boolean isUserActive(UUID userId) {
        try {
            InternalUserStatusResponse response = restClient.get()
                    .uri("/api/internal/users/{id}/status", userId)
                    .retrieve()
                    .body(InternalUserStatusResponse.class);
            return response == null || response.enabled();
        } catch (Exception ex) {
            log.warn("Unable to reach Auth Service for userId={} account status check; defaulting to active ({})",
                    userId, ex.getClass().getSimpleName());
            return true;
        }
    }
}
