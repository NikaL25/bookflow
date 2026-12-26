package com.bookflow.auth.user.service;

import com.bookflow.auth.common.PageResponse;
import com.bookflow.auth.exception.BusinessRuleException;
import com.bookflow.auth.exception.InvalidCredentialsException;
import com.bookflow.auth.exception.ResourceNotFoundException;
import com.bookflow.auth.role.entity.Role;
import com.bookflow.auth.role.entity.RoleName;
import com.bookflow.auth.role.repository.RoleRepository;
import com.bookflow.auth.token.service.RefreshTokenService;
import com.bookflow.auth.user.entity.User;
import com.bookflow.auth.user.mapper.UserMapper;
import com.bookflow.auth.user.repository.UserRepository;
import com.bookflow.auth.user.request.ChangePasswordRequest;
import com.bookflow.auth.user.request.UpdateUserRoleRequest;
import com.bookflow.auth.user.request.UpdateUserStatusRequest;
import com.bookflow.auth.user.request.UserProfilePatchRequest;
import com.bookflow.auth.user.request.UserProfileUpdateRequest;
import com.bookflow.auth.user.response.InternalUserStatusResponse;
import com.bookflow.auth.user.response.UserResponse;
import com.bookflow.auth.user.response.UserStatsResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    @Transactional(readOnly = true)
    public UserResponse getMyProfile(UUID currentUserId) {
        return userMapper.toResponse(findUserOrThrow(currentUserId));
    }

    @Transactional
    public UserResponse replaceMyProfile(UUID currentUserId, UserProfileUpdateRequest request) {
        User user = findUserOrThrow(currentUserId);
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setPhoneNumber(normalizeOptional(request.phoneNumber()));
        return userMapper.toResponse(userRepository.save(user));
    }

    @Transactional
    public UserResponse patchMyProfile(UUID currentUserId, UserProfilePatchRequest request) {
        User user = findUserOrThrow(currentUserId);
        if (request.firstName() != null) {
            String trimmed = request.firstName().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessRuleException("First name must not be blank");
            }
            user.setFirstName(trimmed);
        }
        if (request.lastName() != null) {
            String trimmed = request.lastName().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessRuleException("Last name must not be blank");
            }
            user.setLastName(trimmed);
        }
        if (request.phoneNumber() != null) {
            user.setPhoneNumber(normalizeOptional(request.phoneNumber()));
        }
        return userMapper.toResponse(userRepository.save(user));
    }

    @Transactional
    public void updateMyPassword(UUID currentUserId, ChangePasswordRequest request) {
        User user = findUserOrThrow(currentUserId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Current password does not match");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenService.revokeAllActiveTokensForUser(currentUserId);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> listUsers(String search, Boolean enabled, Pageable pageable) {
        String searchPattern = (search == null || search.isBlank())
                ? null
                : "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        Page<UserResponse> page = userRepository.searchUsers(searchPattern, enabled, pageable)
                .map(userMapper::toResponse);
        return PageResponse.from(page);
    }

    @Transactional(readOnly = true)
    public UserStatsResponse getUserStats() {
        long total = userRepository.count();
        long active = userRepository.countByEnabledTrue();
        return new UserStatsResponse(total, active, Math.max(0L, total - active));
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(UUID userId) {
        return userMapper.toResponse(findUserOrThrow(userId));
    }

    @Transactional(readOnly = true)
    public InternalUserStatusResponse getInternalStatus(UUID userId) {
        return userRepository.findById(userId)
                .map(user -> new InternalUserStatusResponse(user.getId(), Boolean.TRUE.equals(user.getEnabled())))
                .orElseGet(() -> new InternalUserStatusResponse(userId, false));
    }

    @Transactional
    public UserResponse updateUserStatus(UUID targetUserId, UpdateUserStatusRequest request) {
        User target = findUserOrThrow(targetUserId);
        boolean newStatus = Boolean.TRUE.equals(request.enabled());

        if (!newStatus && Boolean.TRUE.equals(target.getEnabled()) && target.hasRole(RoleName.ADMIN)) {
            ensureNotLastActiveAdmin(targetUserId);
        }

        target.setEnabled(newStatus);
        User saved = userRepository.save(target);

        if (!newStatus) {
            refreshTokenService.revokeAllActiveTokensForUser(targetUserId);
        }
        log.info("Updated account status for userId={} enabled={}", targetUserId, newStatus);
        return userMapper.toResponse(saved);
    }

    @Transactional
    public UserResponse updateUserRoles(UUID targetUserId, UpdateUserRoleRequest request) {
        User target = findUserOrThrow(targetUserId);
        Set<RoleName> requestedRoleNames = request.roles();

        boolean removingAdminFromActiveAdmin = Boolean.TRUE.equals(target.getEnabled())
                && target.hasRole(RoleName.ADMIN)
                && !requestedRoleNames.contains(RoleName.ADMIN);

        if (removingAdminFromActiveAdmin) {
            ensureNotLastActiveAdmin(targetUserId);
        }

        Set<Role> resolvedRoles = roleRepository.findByNameIn(requestedRoleNames);
        if (resolvedRoles.size() != requestedRoleNames.size()) {
            throw new BusinessRuleException("One or more requested roles do not exist");
        }

        target.setRoles(new HashSet<>(resolvedRoles));
        User saved = userRepository.save(target);
        log.info("Updated roles for userId={} roles={}", targetUserId, requestedRoleNames);
        return userMapper.toResponse(saved);
    }

    private void ensureNotLastActiveAdmin(UUID targetAdminId) {
        List<User> activeAdmins = userRepository.findActiveUsersByRoleForUpdate(RoleName.ADMIN);
        long otherActiveAdmins = activeAdmins.stream()
                .filter(admin -> !admin.getId().equals(targetAdminId))
                .count();
        if (otherActiveAdmins == 0) {
            throw new BusinessRuleException("Cannot remove or disable the last active administrator");
        }
    }

    private User findUserOrThrow(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
