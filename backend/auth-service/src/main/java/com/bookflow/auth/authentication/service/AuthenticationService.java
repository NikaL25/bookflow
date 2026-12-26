package com.bookflow.auth.authentication.service;

import com.bookflow.auth.authentication.request.LoginRequest;
import com.bookflow.auth.authentication.request.RegisterRequest;
import com.bookflow.auth.authentication.response.AuthenticationResponse;
import com.bookflow.auth.exception.AccountDisabledException;
import com.bookflow.auth.exception.DuplicateResourceException;
import com.bookflow.auth.exception.InvalidCredentialsException;
import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.role.repository.RoleRepository;
import com.bookflow.auth.token.dto.IssuedRefreshToken;
import com.bookflow.auth.token.service.JwtTokenService;
import com.bookflow.auth.token.service.RefreshTokenService;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.mapper.UserMapper;
import com.bookflow.auth.user.repository.UserRepository;
import com.bookflow.auth.user.response.UserResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationService {

    public record AuthSessionResult(AuthenticationResponse response, String rawRefreshToken, long refreshMaxAgeSeconds) {
    }

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final UserMapper userMapper;

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }

        Role userRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new IllegalStateException("Default USER role is missing from database"));

        User user = User.builder()
                .firstName(request.firstName().trim())
                .lastName(request.lastName().trim())
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .phoneNumber(normalizeOptional(request.phoneNumber()))
                .enabled(true)
                .roles(Set.of(userRole))
                .build();

        User saved = userRepository.save(user);
        log.info("Registered new user userId={}", saved.getId());
        return userMapper.toResponse(saved);
    }

    @Transactional
    public AuthSessionResult login(LoginRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(normalizedEmail, request.password())
            );
        } catch (DisabledException ex) {
            throw new AccountDisabledException("Account is disabled");
        } catch (AuthenticationException ex) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        IssuedRefreshToken refreshToken = refreshTokenService.createInitialRefreshToken(user);
        String accessToken = jwtTokenService.generateAccessToken(user);

        AuthenticationResponse response = AuthenticationResponse.bearer(
                accessToken,
                jwtTokenService.getAccessExpirationSeconds(),
                userMapper.toResponse(user)
        );
        return new AuthSessionResult(response, refreshToken.rawToken(), refreshToken.expiresInSeconds());
    }

    @Transactional
    public AuthSessionResult refresh(String rawRefreshToken) {
        IssuedRefreshToken rotated = refreshTokenService.rotateRefreshToken(rawRefreshToken);
        User user = rotated.user();
        String accessToken = jwtTokenService.generateAccessToken(user);

        AuthenticationResponse response = AuthenticationResponse.bearer(
                accessToken,
                jwtTokenService.getAccessExpirationSeconds(),
                userMapper.toResponse(user)
        );
        return new AuthSessionResult(response, rotated.rawToken(), rotated.expiresInSeconds());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeSingleTokenIfPresent(rawRefreshToken);
    }

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
