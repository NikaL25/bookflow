package com.bookflow.auth;

import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.role.repository.RoleRepository;
import com.bookflow.auth.token.repository.RefreshTokenRepository;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthAndUserIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        registry.add("app.jwt.private-key-location", () -> keysDir.resolve("private.pem").toUri().toString());
        registry.add("app.jwt.public-key-location", () -> keysDir.resolve("public.pem").toUri().toString());
        registry.add("app.seed.demo-users", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String validSampleInput;

    @BeforeEach
    void setUp() {
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
        validSampleInput = "BookFlow" + UUID.randomUUID().toString().substring(0, 6) + "9";
    }

    @Test
    void registersUserWithNormalizedEmailBcryptHashAndAutomaticUserRole() throws Exception {
        String rawEmail = "  John.Reader@Example.COM  ";
        Map<String, Object> payload = Map.of(
                "firstName", "John",
                "lastName", "Reader",
                "email", rawEmail,
                "password", validSampleInput,
                "phoneNumber", "+12025550101",
                "roles", List.of("ADMIN")
        );

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("john.reader@example.com"))
                .andExpect(jsonPath("$.firstName").value("John"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        UUID createdId = UUID.fromString(body.get("id").asText());

        User persisted = userRepository.findById(createdId).orElseThrow();
        assertThat(persisted.getEmail()).isEqualTo("john.reader@example.com");
        assertThat(persisted.getPasswordHash()).isNotEqualTo(validSampleInput);
        assertThat(passwordEncoder.matches(validSampleInput, persisted.getPasswordHash())).isTrue();
        assertThat(persisted.getRoles()).extracting(Role::getName).containsExactly(RoleName.USER);
    }

    @Test
    void rejectsDuplicateEmailCaseInsensitively() throws Exception {
        registerViaApi("alice@bookflow.test", "Alice", "Smith");

        Map<String, Object> duplicatePayload = Map.of(
                "firstName", "Alice",
                "lastName", "Duplicate",
                "email", "ALICE@bookflow.test",
                "password", validSampleInput
        );

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicatePayload)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    @Test
    void logsInSuccessfullyRejectsInvalidCredentialsAndRejectsDisabledAccounts() throws Exception {
        UUID userId = registerViaApi("bob@bookflow.test", "Bob", "Taylor");

        // Wrong credentials -> 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "bob@bookflow.test",
                                "password", "WrongInput999"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Valid login -> 200 with access token + HttpOnly refresh cookie + no refreshToken in JSON
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "BOB@bookflow.test",
                                "password", validSampleInput
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.email").value("bob@bookflow.test"))
                .andReturn();

        List<String> setCookies = loginResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).anyMatch(c -> c.contains("bookflow_refresh_token=") && c.contains("HttpOnly"));
        assertThat(setCookies).anyMatch(c -> c.contains("XSRF-TOKEN="));

        // Disable account -> 403
        User bob = userRepository.findById(userId).orElseThrow();
        bob.setEnabled(false);
        userRepository.saveAndFlush(bob);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "bob@bookflow.test",
                                "password", validSampleInput
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void enforcesUserOwnershipAndBlocksPrivilegeEscalation() throws Exception {
        UUID user1Id = registerViaApi("reader1@bookflow.test", "Reader", "One");
        UUID user2Id = registerViaApi("reader2@bookflow.test", "Reader", "Two");

        String user1Token = loginAndGetAccessToken("reader1@bookflow.test");

        // Own profile GET & PUT
        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user1Id.toString()))
                .andExpect(jsonPath("$.email").value("reader1@bookflow.test"));

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", "UpdatedFirst",
                                "lastName", "UpdatedLast",
                                "phoneNumber", "+12025550177"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("UpdatedFirst"))
                .andExpect(jsonPath("$.lastName").value("UpdatedLast"))
                .andExpect(jsonPath("$.roles[0]").value("USER"));

        mockMvc.perform(patch("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("firstName", "PatchedFirst"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("PatchedFirst"))
                .andExpect(jsonPath("$.lastName").value("UpdatedLast"));

        // Regular USER blocked from administrative & other users' endpoints
        mockMvc.perform(get("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/users/" + user2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/users/" + user1Id + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roles", List.of("USER", "ADMIN")))))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/users/" + user2Id + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsAdminUserManagementAndProtectsLastActiveAdministrator() throws Exception {
        User admin = createUserWithRoles("admin@bookflow.test", Set.of(RoleName.USER, RoleName.ADMIN));
        UUID memberId = registerViaApi("member@bookflow.test", "Regular", "Member");
        String adminToken = loginAndGetAccessToken("admin@bookflow.test");

        // Paginated user listing
        mockMvc.perform(get("/api/users?page=0&size=10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2));

        // Admin views specific user
        mockMvc.perform(get("/api/users/" + memberId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("member@bookflow.test"));

        // Admin blocks and unblocks member
        mockMvc.perform(patch("/api/users/" + memberId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        // Cannot disable the last active administrator
        mockMvc.perform(patch("/api/users/" + admin.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", false))))
                .andExpect(status().isUnprocessableEntity());

        // Cannot demote the last active administrator
        mockMvc.perform(patch("/api/users/" + admin.getId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roles", List.of("USER")))))
                .andExpect(status().isUnprocessableEntity());

        // Re-enable member, promote to ADMIN, then original admin can safely be demoted
        mockMvc.perform(patch("/api/users/" + memberId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("enabled", true))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/users/" + memberId + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roles", List.of("USER", "ADMIN")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(2));

        mockMvc.perform(patch("/api/users/" + admin.getId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("roles", List.of("USER")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("USER"));
    }

    @Test
    void rotatesRefreshTokenDetectsReuseAndSupportsLogout() throws Exception {
        registerViaApi("rotate@bookflow.test", "Rotate", "Tester");

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "rotate@bookflow.test",
                                "password", validSampleInput
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        String refresh1 = extractCookieValue(loginResult, "bookflow_refresh_token");
        String csrf1 = extractCookieValue(loginResult, "XSRF-TOKEN");

        // Valid rotation -> 200 with new refresh token
        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("bookflow_refresh_token", refresh1), new Cookie("XSRF-TOKEN", csrf1))
                        .header("X-XSRF-TOKEN", csrf1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String refresh2 = extractCookieValue(refreshResult, "bookflow_refresh_token");
        String csrf2 = extractCookieValue(refreshResult, "XSRF-TOKEN");
        assertThat(refresh2).isNotEqualTo(refresh1);

        // Reuse of old rotated token -> 401 AND revokes entire token family (including refresh2)
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("bookflow_refresh_token", refresh1), new Cookie("XSRF-TOKEN", csrf2))
                        .header("X-XSRF-TOKEN", csrf2))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("bookflow_refresh_token", refresh2), new Cookie("XSRF-TOKEN", csrf2))
                        .header("X-XSRF-TOKEN", csrf2))
                .andExpect(status().isUnauthorized());

        // Fresh login then logout -> revokes token and clears cookie
        MvcResult secondLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "rotate@bookflow.test",
                                "password", validSampleInput
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        String refresh3 = extractCookieValue(secondLogin, "bookflow_refresh_token");
        String csrf3 = extractCookieValue(secondLogin, "XSRF-TOKEN");

        mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie("bookflow_refresh_token", refresh3), new Cookie("XSRF-TOKEN", csrf3))
                        .header("X-XSRF-TOKEN", csrf3))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("bookflow_refresh_token", refresh3), new Cookie("XSRF-TOKEN", csrf3))
                        .header("X-XSRF-TOKEN", csrf3))
                .andExpect(status().isUnauthorized());
    }

    private UUID registerViaApi(String email, String firstName, String lastName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", firstName,
                                "lastName", lastName,
                                "email", email,
                                "password", validSampleInput
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private String loginAndGetAccessToken(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", validSampleInput
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private User createUserWithRoles(String email, Set<RoleName> roleNames) {
        Set<Role> roles = roleRepository.findByNameIn(roleNames);
        User user = User.builder()
                .firstName("System")
                .lastName("Admin")
                .email(email)
                .passwordHash(passwordEncoder.encode(validSampleInput))
                .enabled(true)
                .roles(roles)
                .build();
        return userRepository.saveAndFlush(user);
    }

    private String extractCookieValue(MvcResult result, String cookieName) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith(cookieName + "="))
                .findFirst()
                .map(header -> header.substring((cookieName + "=").length()).split(";")[0])
                .orElseThrow(() -> new AssertionError("Missing Set-Cookie header for " + cookieName));
    }
}
