package com.bookflow.auth.token.service;

import com.bookflow.auth.config.AppProperties;
import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.user.entity.User;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    private static RSAPublicKey publicKey;
    private static RSAPrivateKey privateKey;
    private static RSAPublicKey otherPublicKey;

    @BeforeAll
    static void generateTestKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);

        KeyPair primary = generator.generateKeyPair();
        publicKey = (RSAPublicKey) primary.getPublic();
        privateKey = (RSAPrivateKey) primary.getPrivate();

        KeyPair secondary = generator.generateKeyPair();
        otherPublicKey = (RSAPublicKey) secondary.getPublic();
    }

    @Test
    void generatesAndVerifiesRs256AccessTokenWithAllRequiredClaims() {
        Instant fixedNow = Instant.now();
        JwtTokenService tokenService = buildService("bookflow-auth-service", 900, Clock.fixed(fixedNow, ZoneOffset.UTC));
        User user = sampleUser();

        String jwtValue = tokenService.generateAccessToken(user);

        JwtDecoder decoder = buildDecoder(publicKey, "bookflow-auth-service");
        Jwt decoded = decoder.decode(jwtValue);

        assertThat(decoded.getHeaders().get("alg")).isEqualTo("RS256");
        assertThat(decoded.getSubject()).isEqualTo(user.getId().toString());
        assertThat(decoded.getClaimAsString("email")).isEqualTo(user.getEmail());
        assertThat(decoded.getClaimAsStringList("roles")).containsExactly("ADMIN", "USER");
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("bookflow-auth-service");
        assertThat(decoded.getId()).isNotBlank();
        assertThat(decoded.getIssuedAt()).isEqualTo(fixedNow.truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        assertThat(decoded.getExpiresAt()).isEqualTo(fixedNow.plusSeconds(900).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    @Test
    void rejectsTokenWithInvalidSignature() {
        JwtTokenService tokenService = buildService("bookflow-auth-service", 900, Clock.systemUTC());
        String jwtValue = tokenService.generateAccessToken(sampleUser());

        JwtDecoder wrongKeyDecoder = buildDecoder(otherPublicKey, "bookflow-auth-service");

        assertThatThrownBy(() -> wrongKeyDecoder.decode(jwtValue))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenWithMismatchedIssuer() {
        JwtTokenService tokenService = buildService("unexpected-issuer", 900, Clock.systemUTC());
        String jwtValue = tokenService.generateAccessToken(sampleUser());

        JwtDecoder expectedIssuerDecoder = buildDecoder(publicKey, "bookflow-auth-service");

        assertThatThrownBy(() -> expectedIssuerDecoder.decode(jwtValue))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("iss");
    }

    @Test
    void rejectsExpiredToken() {
        Instant pastTime = Instant.now().minusSeconds(1800);
        JwtTokenService tokenService = buildService("bookflow-auth-service", 60, Clock.fixed(pastTime, ZoneOffset.UTC));
        String expiredJwt = tokenService.generateAccessToken(sampleUser());

        JwtDecoder decoder = buildDecoder(publicKey, "bookflow-auth-service");

        assertThatThrownBy(() -> decoder.decode(expiredJwt))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    private JwtTokenService buildService(String issuer, long accessSeconds, Clock clock) {
        AppProperties properties = new AppProperties();
        properties.getJwt().setIssuer(issuer);
        properties.getJwt().setAccessExpirationSeconds(accessSeconds);

        RSAKey rsaKey = new RSAKey.Builder(publicKey).privateKey(privateKey).keyID("test-key").build();
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
        return new JwtTokenService(encoder, properties, clock);
    }

    private JwtDecoder buildDecoder(RSAPublicKey key, String expectedIssuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(key)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(expectedIssuer));
        return decoder;
    }

    private User sampleUser() {
        return User.builder()
                .id(UUID.randomUUID())
                .firstName("Ada")
                .lastName("Lovelace")
                .email("ada@bookflow.test")
                .passwordHash("encoded")
                .enabled(true)
                .roles(Set.of(new Role(1L, RoleName.USER), new Role(2L, RoleName.ADMIN)))
                .build();
    }
}
