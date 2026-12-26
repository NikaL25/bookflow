package com.bookflow.library;

import com.bookflow.library.config.RedisCacheConfig;
import com.bookflow.library.security.AuthenticatedUser;
import com.bookflow.library.security.SecurityUtils;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Import(LibraryFoundationIntegrationTest.TestSecurityProbeController.class)
class LibraryFoundationIntegrationTest {

    private static final String TEST_REDIS_PASSWORD = "test-redis-password";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("library_db")
            .withUsername("library_user")
            .withPassword("library_test_pwd");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379)
            .withCommand("redis-server", "--requirepass", TEST_REDIS_PASSWORD);

    private static RSAPrivateKey existingPrivateKey;
    private static RSAPrivateKey foreignPrivateKey;

    @BeforeAll
    static void loadTestSigningKeys() throws Exception {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        String pem = Files.readString(keysDir.resolve("private.pem"), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        existingPrivateKey = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair foreign = kpg.generateKeyPair();
        foreignPrivateKey = (RSAPrivateKey) foreign.getPrivate();
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        registry.add("app.jwt.public-key-location", () -> keysDir.resolve("public.pem").toUri().toString());
        registry.add("app.jwt.issuer", () -> "bookflow-auth-service");
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> TEST_REDIS_PASSWORD);
    }

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RedisConnectionFactory redisConnectionFactory;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private MockMvc mockMvc;

    public record SampleCachedItem(UUID id, String label, LocalDateTime createdAt) {
    }

    @TestConfiguration
    static class TestSecurityProbeController {
        @RestController
        static class ProbeEndpoints {
            @GetMapping("/api/test/me")
            public AuthenticatedUser me() {
                return SecurityUtils.currentUser();
            }

            @GetMapping("/api/admin/test-only")
            @PreAuthorize("hasRole('ADMIN')")
            public Map<String, String> adminOnly() {
                return Map.of("access", "granted");
            }
        }
    }

    @Test
    void verifiesDatabaseIsolationFlywayExecutionAndNoPrivateKeyLoaded() {
        String currentDb = jdbcTemplate.queryForObject("SELECT current_database()", String.class);
        assertThat(currentDb).isEqualTo("library_db");

        Integer appliedMigrations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true AND version = '1'",
                Integer.class
        );
        assertThat(appliedMigrations).isEqualTo(1);

        // Ensure Library Service never loads an RSA private key bean
        assertThat(applicationContext.getBeansOfType(RSAPrivateKey.class)).isEmpty();
    }

    @Test
    void verifiesRedisConnectivityAndSafeJsonCacheSerialization() {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            assertThat(connection.ping()).isEqualTo("PONG");
        }

        Cache booksCache = cacheManager.getCache(RedisCacheConfig.CACHE_BOOK_DETAILS);
        assertThat(booksCache).isNotNull();

        UUID id = UUID.randomUUID();
        SampleCachedItem item = new SampleCachedItem(id, "Clean Architecture", LocalDateTime.of(2026, 12, 25, 10, 0));
        booksCache.put(id.toString(), item);

        SampleCachedItem cached = booksCache.get(id.toString(), SampleCachedItem.class);
        assertThat(cached).isEqualTo(item);

        // Verify raw value stored in Redis is JSON, not Java binary serialization
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            byte[] raw = connection.stringCommands()
                    .get(("bookflow:library:books::" + id).getBytes(StandardCharsets.UTF_8));
            assertThat(raw).isNotNull();
            String json = new String(raw, StandardCharsets.UTF_8);
            assertThat(json).contains("Clean Architecture").contains("2026-12-25T10:00:00");
        }
    }

    @Test
    void exposesPublicHealthEndpointWithInstanceDiagnosticHeader() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Service-Instance", "library-service-test"))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void validatesRs256JwtClaimsAuthoritiesAndRejectsInvalidTokens() throws Exception {
        // Missing JWT -> 401
        mockMvc.perform(get("/api/test/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Invalid signature -> 401
        String invalidSig = signToken(foreignPrivateKey, UUID.randomUUID(), "bookflow-auth-service", List.of("USER"), 900);
        mockMvc.perform(get("/api/test/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + invalidSig))
                .andExpect(status().isUnauthorized());

        // Expired token -> 401
        String expired = signToken(existingPrivateKey, UUID.randomUUID(), "bookflow-auth-service", List.of("USER"), -120);
        mockMvc.perform(get("/api/test/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        // Wrong issuer -> 401
        String wrongIssuer = signToken(existingPrivateKey, UUID.randomUUID(), "untrusted-issuer", List.of("USER"), 900);
        mockMvc.perform(get("/api/test/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());

        // Valid USER token -> extracts principal strictly from JWT (ignores spoofed X-User-Id)
        UUID userId = UUID.randomUUID();
        String userJwt = signToken(existingPrivateKey, userId, "bookflow-auth-service", List.of("USER"), 900);

        mockMvc.perform(get("/api/test/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.email").value("reader@bookflow.local"))
                .andExpect(jsonPath("$.roles[0]").value("USER"));

        // USER denied on ADMIN endpoint -> 403
        mockMvc.perform(get("/api/admin/test-only")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Valid ADMIN token permitted -> 200
        String adminJwt = signToken(existingPrivateKey, UUID.randomUUID(), "bookflow-auth-service", List.of("USER", "ADMIN"), 900);
        mockMvc.perform(get("/api/admin/test-only")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access").value("granted"));
    }

    private static String signToken(
            RSAPrivateKey privateKey,
            UUID userId,
            String issuer,
            List<String> roles,
            long expiresInSeconds
    ) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(expiresInSeconds)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email", "reader@bookflow.local")
                .claim("roles", roles)
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(privateKey));
        return signedJWT.serialize();
    }
}
