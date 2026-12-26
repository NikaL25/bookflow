package com.bookflow.auth.config;

import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.role.repository.RoleRepository;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/**
 * Opt-in, idempotent development user seeder enabled only when `app.seed.demo-users=true`.
 * Never logs credentials and skips seeding any account whose password is not explicitly configured.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.seed.demo-users", havingValue = "true")
public class DemoUserSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties appProperties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        AppProperties.Seed seed = appProperties.getSeed();
        Role userRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new IllegalStateException("USER role missing from auth_db"));
        Role adminRole = roleRepository.findByName(RoleName.ADMIN)
                .orElseThrow(() -> new IllegalStateException("ADMIN role missing from auth_db"));

        seedAccountIfMissing(
                seed.getAdminEmail(),
                seed.getAdminPassword(),
                "BookFlow",
                "Administrator",
                Set.of(userRole, adminRole)
        );

        seedAccountIfMissing(
                seed.getReaderEmail(),
                seed.getReaderPassword(),
                "Demo",
                "Reader",
                Set.of(userRole)
        );
    }

    private void seedAccountIfMissing(
            String email,
            String rawPassword,
            String firstName,
            String lastName,
            Set<Role> roles
    ) {
        if (email == null || email.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            return;
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return;
        }

        User user = User.builder()
                .firstName(firstName)
                .lastName(lastName)
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(rawPassword))
                .enabled(true)
                .roles(roles)
                .build();
        userRepository.save(user);
        log.info("Seeded development account email={} roles={}",
                normalizedEmail,
                roles.stream().map(r -> r.getName().name()).sorted().toList());
    }
}
