package com.bookflow.auth.token.service;

import com.bookflow.auth.config.AppProperties;
import com.bookflow.auth.exception.CsrfValidationException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CookieService {

    private final AppProperties appProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public ResponseCookie buildRefreshCookie(String rawRefreshToken, long maxAgeSeconds) {
        AppProperties.Cookie cfg = appProperties.getCookie();
        return ResponseCookie.from(cfg.getRefreshCookieName(), rawRefreshToken)
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path("/api/auth")
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .build();
    }

    public ResponseCookie clearRefreshCookie() {
        AppProperties.Cookie cfg = appProperties.getCookie();
        return ResponseCookie.from(cfg.getRefreshCookieName(), "")
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path("/api/auth")
                .maxAge(Duration.ZERO)
                .build();
    }

    public String generateCsrfToken() {
        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public ResponseCookie buildCsrfCookie(String csrfToken, long maxAgeSeconds) {
        AppProperties.Cookie cfg = appProperties.getCookie();
        return ResponseCookie.from(cfg.getCsrfCookieName(), csrfToken)
                .httpOnly(false)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path("/")
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .build();
    }

    public ResponseCookie clearCsrfCookie() {
        AppProperties.Cookie cfg = appProperties.getCookie();
        return ResponseCookie.from(cfg.getCsrfCookieName(), "")
                .httpOnly(false)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
    }

    public Optional<String> extractRefreshToken(HttpServletRequest request) {
        return extractCookieValue(request, appProperties.getCookie().getRefreshCookieName());
    }

    public void validateCsrfAndOrigin(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        List<String> allowedOrigins = appProperties.getCors().getAllowedOrigins().stream()
                .flatMap(entry -> Arrays.stream(entry.split(",")))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        List<String> allowedPatterns = appProperties.getCors().getAllowedOriginPatterns().stream()
                .flatMap(entry -> Arrays.stream(entry.split(",")))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !"*".equals(s))
                .toList();
        if (origin != null && !origin.isBlank() && (!allowedOrigins.isEmpty() || !allowedPatterns.isEmpty())) {
            boolean exactMatch = allowedOrigins.contains(origin);
            boolean patternMatch = allowedPatterns.stream().anyMatch(pattern -> matchesOriginPattern(origin, pattern));
            if (!exactMatch && !patternMatch) {
                throw new CsrfValidationException("Request origin is not permitted");
            }
        }

        String cookieToken = extractCookieValue(request, appProperties.getCookie().getCsrfCookieName())
                .orElseThrow(() -> new CsrfValidationException("Missing CSRF cookie"));
        String headerToken = request.getHeader(appProperties.getCookie().getCsrfHeaderName());

        if (headerToken == null || headerToken.isBlank()) {
            throw new CsrfValidationException("Missing CSRF header");
        }

        boolean matches = MessageDigest.isEqual(
                cookieToken.getBytes(StandardCharsets.UTF_8),
                headerToken.getBytes(StandardCharsets.UTF_8)
        );
        if (!matches) {
            throw new CsrfValidationException("CSRF token mismatch");
        }
    }

    private Optional<String> extractCookieValue(HttpServletRequest request, String cookieName) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
                .filter(c -> cookieName.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank())
                .map(Cookie::getValue)
                .findFirst();
    }

    private static boolean matchesOriginPattern(String origin, String pattern) {
        String[] parts = pattern.split("\\*", -1);
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < parts.length; i++) {
            regex.append(java.util.regex.Pattern.quote(parts[i]));
            if (i < parts.length - 1) {
                regex.append("[^/]*");
            }
        }
        regex.append("$");
        return origin.matches(regex.toString());
    }
}
