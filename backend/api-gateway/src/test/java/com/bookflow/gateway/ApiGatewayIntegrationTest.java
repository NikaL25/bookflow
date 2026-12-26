package com.bookflow.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiGatewayIntegrationTest {

    private static HttpServer authServer;
    private static HttpServer libraryServer1;
    private static HttpServer libraryServer2;

    private static final AtomicInteger library1Hits = new AtomicInteger(0);
    private static final AtomicInteger library2Hits = new AtomicInteger(0);

    private static RSAPrivateKey existingPrivateKey;
    private static RSAPrivateKey foreignPrivateKey;

    @LocalServerPort
    private int serverPort;

    private WebTestClient webTestClient;

    @BeforeEach
    void initWebTestClient() {
        this.webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + serverPort)
                .build();
    }

    @BeforeAll
    static void startMockDownstreamServersAndLoadKeys() throws Exception {
        authServer = createStubServer("auth-service", null);
        libraryServer1 = createStubServer("library-service-1", library1Hits);
        libraryServer2 = createStubServer("library-service-2", library2Hits);

        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        String pem = Files.readString(keysDir.resolve("private.pem"), StandardCharsets.UTF_8)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] decoded = Base64.getDecoder().decode(pem);
        existingPrivateKey = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(decoded));

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair foreignPair = kpg.generateKeyPair();
        foreignPrivateKey = (RSAPrivateKey) foreignPair.getPrivate();
    }

    @AfterAll
    static void stopServers() {
        if (authServer != null) authServer.stop(0);
        if (libraryServer1 != null) libraryServer1.stop(0);
        if (libraryServer2 != null) libraryServer2.stop(0);
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        // Gateway ONLY receives the public key
        registry.add("app.jwt.public-key-location", () -> keysDir.resolve("public.pem").toUri().toString());
        registry.add("app.jwt.issuer", () -> "bookflow-auth-service");
        registry.add("AUTH_SERVICE_URI", () -> "http://127.0.0.1:" + authServer.getAddress().getPort());
        registry.add("LIBRARY_SERVICE_1_URI", () -> "http://127.0.0.1:" + libraryServer1.getAddress().getPort());
        registry.add("LIBRARY_SERVICE_2_URI", () -> "http://127.0.0.1:" + libraryServer2.getAddress().getPort());
    }

    @Test
    void routesPublicAuthEndpointsWithoutJwt() {
        webTestClient.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"email\":\"user@example.com\",\"password\":\"test\"}")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.service").isEqualTo("auth-service")
                .jsonPath("$.path").isEqualTo("/api/auth/login");
    }

    @Test
    void rejectsMissingInvalidExpiredAndWrongIssuerJwts() throws Exception {
        // Missing JWT
        webTestClient.get()
                .uri("/api/users/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.error").isEqualTo("UNAUTHORIZED");

        // Invalid signature (signed by foreign private key)
        String foreignJwt = signToken(foreignPrivateKey, "bookflow-auth-service", List.of("USER"), 900);
        webTestClient.get()
                .uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + foreignJwt)
                .exchange()
                .expectStatus().isUnauthorized();

        // Expired JWT
        String expiredJwt = signToken(existingPrivateKey, "bookflow-auth-service", List.of("USER"), -120);
        webTestClient.get()
                .uri("/api/reservations/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwt)
                .exchange()
                .expectStatus().isUnauthorized();

        // Wrong issuer JWT
        String wrongIssuerJwt = signToken(existingPrivateKey, "other-issuer", List.of("USER"), 900);
        webTestClient.get()
                .uri("/api/loans/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIssuerJwt)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void routesProtectedAuthAndLibraryRequestsWithValidRs256JwtAndStripsUntrustedHeaders() throws Exception {
        String userJwt = signToken(existingPrivateKey, "bookflow-auth-service", List.of("USER"), 900);
        String adminJwt = signToken(existingPrivateKey, "bookflow-auth-service", List.of("USER", "ADMIN"), 900);

        // Auth route with valid JWT + spoofed X-User-Id header stripped
        webTestClient.get()
                .uri("/api/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                .header("X-User-Id", "spoofed-id")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("auth-service")
                .jsonPath("$.spoofedHeaderPresent").isEqualTo(false);

        // Protected library endpoints
        webTestClient.get()
                .uri("/api/reservations/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/reservations/my");

        webTestClient.get()
                .uri("/api/loans/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/loans/my");

        // Sub-path /api/books/{id}/queue requires authentication (not open like /api/books/{id})
        webTestClient.get()
                .uri("/api/books/" + UUID.randomUUID() + "/queue")
                .exchange()
                .expectStatus().isUnauthorized();

        // Admin route rejected for USER (403), permitted for ADMIN (200)
        webTestClient.get()
                .uri("/api/admin/statistics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.status").isEqualTo(403);

        webTestClient.get()
                .uri("/api/admin/statistics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.path").isEqualTo("/api/admin/statistics");
    }

    @Test
    void loadBalancesTrafficAcrossBothLibraryServiceInstances() {
        library1Hits.set(0);
        library2Hits.set(0);
        Set<String> observedInstances = new HashSet<>();

        for (int i = 0; i < 6; i++) {
            String instance = webTestClient.get()
                    .uri("/api/books")
                    .exchange()
                    .expectStatus().isOk()
                    .returnResult(String.class)
                    .getResponseHeaders()
                    .getFirst("X-Service-Instance");
            assertThat(instance).isNotBlank();
            observedInstances.add(instance);
        }

        assertThat(observedInstances).containsExactlyInAnyOrder("library-service-1", "library-service-2");
        assertThat(library1Hits.get()).isEqualTo(3);
        assertThat(library2Hits.get()).isEqualTo(3);
    }

    @Test
    void enforcesExplicitCorsPreflightSecurityHeadersAndHealthEndpoints() {
        // Allowed CORS preflight
        webTestClient.options()
                .uri("/api/books")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173")
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");

        // Disallowed origin rejected
        webTestClient.options()
                .uri("/api/books")
                .header(HttpHeaders.ORIGIN, "https://untrusted.example.com")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);

        // Security headers & Actuator / Gateway health endpoints
        webTestClient.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectHeader().valueEquals("Referrer-Policy", "strict-origin-when-cross-origin")
                .expectHeader().exists("Content-Security-Policy")
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get()
                .uri("/api/gateway/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.service").isEqualTo("api-gateway");
    }

    private static HttpServer createStubServer(String instanceName, AtomicInteger counter) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if (counter != null) {
                counter.incrementAndGet();
            }
            boolean spoofedPresent = exchange.getRequestHeaders().containsKey("X-User-Id");
            String body = String.format(
                    "{\"service\":\"%s\",\"path\":\"%s\",\"spoofedHeaderPresent\":%s}",
                    instanceName,
                    exchange.getRequestURI().getPath(),
                    spoofedPresent
            );
            byte[] responseBytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("X-Service-Instance", instanceName);
            exchange.sendResponseHeaders(200, responseBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(responseBytes);
            }
        });
        server.start();
        return server;
    }

    private static String signToken(RSAPrivateKey privateKey, String issuer, List<String> roles, long expiresInSeconds) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(expiresInSeconds)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email", "gateway.test@bookflow.local")
                .claim("roles", roles)
                .build();
        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        signedJWT.sign(new RSASSASigner(privateKey));
        return signedJWT.serialize();
    }
}
