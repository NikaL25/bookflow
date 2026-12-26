package com.bookflow.library.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Loads only the RSA public key for independent RS256 JWT validation.
 * Library Service never mounts, reads, or possesses the Auth Service private signing key.
 */
@Configuration
@RequiredArgsConstructor
public class JwtKeyConfig {

    private final LibraryProperties libraryProperties;
    private final ResourceLoader resourceLoader;

    @Bean
    public RSAPublicKey rsaPublicKey() {
        String inlinePem = libraryProperties.getJwt().getPublicKeyPem();
        if (inlinePem != null && !inlinePem.isBlank()) {
            return parsePublicKey(decodeInlineKey(inlinePem));
        }
        Resource resource = resourceLoader.getResource(libraryProperties.getJwt().getPublicKeyLocation());
        return parsePublicKey(readResource(resource));
    }

    @Bean
    public JwtDecoder jwtDecoder(RSAPublicKey rsaPublicKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(rsaPublicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(libraryProperties.getJwt().getIssuer()));
        return decoder;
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
            throw new IllegalStateException("Unable to read JWT public key resource: " + resource, ex);
        }
    }
}
