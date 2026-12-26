package com.bookflow.auth.config;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Configures asymmetric RS256 JWT signing and verification.
 * Only Auth Service loads the RSA private key; downstream services verify tokens with the public key alone.
 */
@Configuration
@RequiredArgsConstructor
public class JwtKeyConfig {

    private final AppProperties appProperties;
    private final ResourceLoader resourceLoader;

    @Bean
    public RSAPrivateKey rsaPrivateKey() {
        String inlinePem = appProperties.getJwt().getPrivateKeyPem();
        if (inlinePem != null && !inlinePem.isBlank()) {
            return parsePrivateKey(decodeInlineKey(inlinePem));
        }
        Resource resource = resourceLoader.getResource(appProperties.getJwt().getPrivateKeyLocation());
        return parsePrivateKey(readResource(resource));
    }

    @Bean
    public RSAPublicKey rsaPublicKey() {
        String inlinePem = appProperties.getJwt().getPublicKeyPem();
        if (inlinePem != null && !inlinePem.isBlank()) {
            return parsePublicKey(decodeInlineKey(inlinePem));
        }
        Resource resource = resourceLoader.getResource(appProperties.getJwt().getPublicKeyLocation());
        return parsePublicKey(readResource(resource));
    }

    @Bean
    public JwtEncoder jwtEncoder(RSAPublicKey rsaPublicKey, RSAPrivateKey rsaPrivateKey) {
        RSAKey rsaKey = new RSAKey.Builder(rsaPublicKey)
                .privateKey(rsaPrivateKey)
                .keyID("bookflow-rs256-key")
                .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
    }

    @Bean
    public JwtDecoder jwtDecoder(RSAPublicKey rsaPublicKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(rsaPublicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(appProperties.getJwt().getIssuer()));
        return decoder;
    }

    public static RSAPrivateKey parsePrivateKey(String pem) {
        try {
            String stripped = pem
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] decoded = Base64.getDecoder().decode(stripped);
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(decoded));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to load RSA PKCS#8 private key", ex);
        }
    }

    public static RSAPublicKey parsePublicKey(String pem) {
        try {
            String stripped = pem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] decoded = Base64.getDecoder().decode(stripped);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to load RSA X.509 public key", ex);
        }
    }

    private static String decodeInlineKey(String raw) {
        String normalized = raw.trim().replace("\\n", "\n");
        if (normalized.contains("-----BEGIN")) {
            return normalized;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(normalized.replaceAll("\\s+", "")), StandardCharsets.UTF_8);
            if (decoded.contains("-----BEGIN")) {
                return decoded;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to raw base64 DER handling
        }
        return normalized;
    }

    private static String readResource(Resource resource) {
        try {
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read JWT key resource: " + resource, ex);
        }
    }
}
