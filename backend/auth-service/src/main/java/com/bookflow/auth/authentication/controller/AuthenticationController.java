package com.bookflow.auth.authentication.controller;

import com.bookflow.auth.authentication.request.LoginRequest;
import com.bookflow.auth.authentication.request.RegisterRequest;
import com.bookflow.auth.authentication.response.AuthenticationResponse;
import com.bookflow.auth.authentication.service.AuthenticationService;
import com.bookflow.auth.config.AppProperties;
import com.bookflow.auth.exception.InvalidRefreshTokenException;
import com.bookflow.auth.token.service.CookieService;
import com.bookflow.auth.user.response.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthenticationController {

    private final AuthenticationService authenticationService;
    private final CookieService cookieService;
    private final AppProperties appProperties;

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        UserResponse created = authenticationService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthenticationResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthenticationService.AuthSessionResult result = authenticationService.login(request);
        String csrfToken = cookieService.generateCsrfToken();

        ResponseCookie refreshCookie = cookieService.buildRefreshCookie(
                result.rawRefreshToken(),
                result.refreshMaxAgeSeconds()
        );
        ResponseCookie csrfCookie = cookieService.buildCsrfCookie(
                csrfToken,
                result.refreshMaxAgeSeconds()
        );

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .header(HttpHeaders.SET_COOKIE, csrfCookie.toString())
                .header(appProperties.getCookie().getCsrfHeaderName(), csrfToken)
                .body(result.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthenticationResponse> refresh(HttpServletRequest request) {
        cookieService.validateCsrfAndOrigin(request);

        String rawRefreshToken = cookieService.extractRefreshToken(request)
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token cookie is missing"));

        try {
            AuthenticationService.AuthSessionResult result = authenticationService.refresh(rawRefreshToken);
            String csrfToken = cookieService.generateCsrfToken();

            ResponseCookie refreshCookie = cookieService.buildRefreshCookie(
                    result.rawRefreshToken(),
                    result.refreshMaxAgeSeconds()
            );
            ResponseCookie csrfCookie = cookieService.buildCsrfCookie(
                    csrfToken,
                    result.refreshMaxAgeSeconds()
            );

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                    .header(HttpHeaders.SET_COOKIE, csrfCookie.toString())
                    .header(appProperties.getCookie().getCsrfHeaderName(), csrfToken)
                    .body(result.response());
        } catch (InvalidRefreshTokenException ex) {
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        cookieService.validateCsrfAndOrigin(request);
        cookieService.extractRefreshToken(request).ifPresent(authenticationService::logout);

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookieService.clearRefreshCookie().toString())
                .header(HttpHeaders.SET_COOKIE, cookieService.clearCsrfCookie().toString())
                .build();
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> bootstrapCsrf() {
        String csrfToken = cookieService.generateCsrfToken();
        ResponseCookie csrfCookie = cookieService.buildCsrfCookie(
                csrfToken,
                appProperties.getJwt().getRefreshExpirationSeconds()
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, csrfCookie.toString())
                .header(appProperties.getCookie().getCsrfHeaderName(), csrfToken)
                .body(Map.of("csrfToken", csrfToken));
    }
}
