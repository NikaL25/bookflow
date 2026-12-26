package com.bookflow.auth;

import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.role.repository.RoleRepository;
import com.bookflow.auth.token.entity.RefreshToken;
import com.bookflow.auth.token.repository.RefreshTokenRepository;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class AuthFoundationIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void registerKeyPaths(DynamicPropertyRegistry registry) {
        Path keysDir = Path.of("").toAbsolutePath().resolve("../../infrastructure/keys").normalize();
        registry.add("app.jwt.private-key-location", () -> keysDir.resolve("private.pem").toUri().toString());
        registry.add("app.jwt.public-key-location", () -> keysDir.resolve("public.pem").toUri().toString());
        registry.add("app.seed.demo-users", () -> "false");
    }

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Test
    void contextLoadsAndFlywaySeedsDefaultRoles() {
        assertThat(roleRepository.findByName(RoleName.USER)).isPresent();
        assertThat(roleRepository.findByName(RoleName.ADMIN)).isPresent();
    }

    @Test
    void persistsUserWithRoleAndEnforcesUniqueEmailConstraint() {
        Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
        String email = "foundation-" + UUID.randomUUID() + "@example.com";

        User user = User.builder()
                .firstName("Elena")
                .lastName("Vance")
                .email(email)
                .passwordHash("encoded-hash-placeholder")
                .phoneNumber("+12025550199")
                .enabled(true)
                .roles(Set.of(userRole))
                .build();

        User saved = userRepository.saveAndFlush(user);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getRoles()).extracting(Role::getName).containsExactly(RoleName.USER);
        assertThat(userRepository.findByEmailIgnoreCase(email.toUpperCase())).isPresent();

        User duplicate = User.builder()
                .firstName("Another")
                .lastName("Reader")
                .email(email)
                .passwordHash("encoded-hash-placeholder")
                .enabled(true)
                .roles(Set.of(userRole))
                .build();

        assertThatThrownBy(() -> userRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void persistsRefreshTokenHashForUser() {
        Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
        User savedUser = userRepository.saveAndFlush(User.builder()
                .firstName("Marcus")
                .lastName("Cole")
                .email("token-test-" + UUID.randomUUID() + "@example.com")
                .passwordHash("encoded-hash-placeholder")
                .enabled(true)
                .roles(Set.of(userRole))
                .build());

        RefreshToken token = RefreshToken.builder()
                .userId(savedUser.getId())
                .familyId(UUID.randomUUID())
                .tokenHash("sha256-" + UUID.randomUUID())
                .expiresAt(LocalDateTime.now(ZoneOffset.UTC).plusDays(7))
                .revoked(false)
                .build();

        RefreshToken savedToken = refreshTokenRepository.saveAndFlush(token);
        assertThat(savedToken.getId()).isNotNull();
        assertThat(savedToken.getRevoked()).isFalse();
    }
}
