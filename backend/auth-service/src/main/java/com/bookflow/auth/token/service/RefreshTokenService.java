package com.bookflow.auth.token.service;

import com.bookflow.auth.config.AppProperties;
import com.bookflow.auth.exception.AccountDisabledException;
import com.bookflow.auth.exception.InvalidRefreshTokenException;
import com.bookflow.auth.token.dto.IssuedRefreshToken;
import com.bookflow.auth.token.entity.RefreshToken;
import com.bookflow.auth.token.repository.RefreshTokenRepository;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final int TOKEN_BYTE_LENGTH = 32;

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenRevocationService revocationService;
    private final UserRepository userRepository;
    private final AppProperties appProperties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public IssuedRefreshToken createInitialRefreshToken(User user) {
        UUID familyId = UUID.randomUUID();
        return createTokenInFamily(user, familyId);
    }

    /**
     * Rotates an active refresh token safely under a PESSIMISTIC_WRITE row lock.
     * If a previously rotated token is presented again, revokes the entire token family immediately.
     */
    @Transactional
    public IssuedRefreshToken rotateRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidRefreshTokenException("Refresh token cookie is missing");
        }

        String tokenHash = hashToken(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new InvalidRefreshTokenException("Invalid refresh token"));

        if (existing.getReplacedByTokenId() != null) {
            log.warn("Refresh token reuse detected for userId={} familyId={}; revoking family",
                    existing.getUserId(), existing.getFamilyId());
            revocationService.revokeFamily(existing.getFamilyId());
            throw new InvalidRefreshTokenException("Refresh token reuse detected; session revoked");
        }

        if (Boolean.TRUE.equals(existing.getRevoked())) {
            throw new InvalidRefreshTokenException("Refresh token has been revoked");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (!existing.getExpiresAt().isAfter(now)) {
            revocationService.revokeFamily(existing.getFamilyId());
            throw new InvalidRefreshTokenException("Refresh token has expired");
        }

        User user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token owner no longer exists"));

        if (!Boolean.TRUE.equals(user.getEnabled())) {
            revocationService.revokeAllForUser(user.getId());
            throw new AccountDisabledException("Account is disabled");
        }

        IssuedRefreshToken replacement = createTokenInFamily(user, existing.getFamilyId());
        existing.setRevoked(true);
        existing.setReplacedByTokenId(replacement.tokenId());
        refreshTokenRepository.save(existing);

        return replacement;
    }

    @Transactional
    public void revokeSingleTokenIfPresent(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String tokenHash = hashToken(rawRefreshToken);
        refreshTokenRepository.findByTokenHashForUpdate(tokenHash).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
    }

    @Transactional
    public void revokeAllActiveTokensForUser(UUID userId) {
        refreshTokenRepository.revokeAllActiveByUserId(userId);
    }

    private IssuedRefreshToken createTokenInFamily(User user, UUID familyId) {
        String rawToken = generateOpaqueToken();
        long lifetimeSeconds = appProperties.getJwt().getRefreshExpirationSeconds();
        LocalDateTime now = LocalDateTime.now(clock);

        RefreshToken entity = RefreshToken.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .familyId(familyId)
                .tokenHash(hashToken(rawToken))
                .expiresAt(now.plusSeconds(lifetimeSeconds))
                .revoked(false)
                .createdAt(now)
                .build();

        refreshTokenRepository.save(entity);
        return new IssuedRefreshToken(entity.getId(), rawToken, lifetimeSeconds, user);
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
