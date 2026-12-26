package com.bookflow.auth.user.controller;

import com.bookflow.auth.common.PageResponse;
import com.bookflow.auth.security.SecurityUtils;
import com.bookflow.auth.user.request.ChangePasswordRequest;
import com.bookflow.auth.user.request.UpdateUserRoleRequest;
import com.bookflow.auth.user.request.UpdateUserStatusRequest;
import com.bookflow.auth.user.request.UserProfilePatchRequest;
import com.bookflow.auth.user.request.UserProfileUpdateRequest;
import com.bookflow.auth.user.response.UserResponse;
import com.bookflow.auth.user.response.UserStatsResponse;
import com.bookflow.auth.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private static final int MAX_PAGE_SIZE = 100;

    private final UserService userService;

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getMyProfile() {
        return ResponseEntity.ok(userService.getMyProfile(SecurityUtils.currentUserId()));
    }

    @PutMapping("/me")
    public ResponseEntity<UserResponse> replaceMyProfile(@Valid @RequestBody UserProfileUpdateRequest request) {
        return ResponseEntity.ok(userService.replaceMyProfile(SecurityUtils.currentUserId(), request));
    }

    @PatchMapping("/me")
    public ResponseEntity<UserResponse> patchMyProfile(@Valid @RequestBody UserProfilePatchRequest request) {
        return ResponseEntity.ok(userService.patchMyProfile(SecurityUtils.currentUserId(), request));
    }

    @PostMapping("/me/password")
    public ResponseEntity<Void> changeMyPassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.updateMyPassword(SecurityUtils.currentUserId(), request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PageResponse<UserResponse>> listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        String safeSortField = switch (sortBy) {
            case "firstName", "lastName", "email", "enabled", "createdAt", "updatedAt" -> sortBy;
            default -> "createdAt";
        };
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(direction, safeSortField));
        return ResponseEntity.ok(userService.listUsers(search, enabled, pageable));
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserStatsResponse> getUserStats() {
        return ResponseEntity.ok(userService.getUserStats());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponse> getUserById(@PathVariable UUID id) {
        return ResponseEntity.ok(userService.getUserById(id));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponse> updateUserStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserStatusRequest request
    ) {
        return ResponseEntity.ok(userService.updateUserStatus(id, request));
    }

    @PatchMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponse> updateUserRoles(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserRoleRequest request
    ) {
        return ResponseEntity.ok(userService.updateUserRoles(id, request));
    }
}
