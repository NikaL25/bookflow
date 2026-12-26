package com.bookflow.auth.user.controller;

import com.bookflow.auth.user.response.InternalUserStatusResponse;
import com.bookflow.auth.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Internal service-to-service endpoint used by Library Service on the private Docker network
 * to verify whether a waiting user account is still active before assigning a physical copy.
 * Not routed through the public API Gateway.
 */
@RestController
@RequestMapping("/api/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final UserService userService;

    @GetMapping("/{id}/status")
    public ResponseEntity<InternalUserStatusResponse> getUserStatus(@PathVariable UUID id) {
        return ResponseEntity.ok(userService.getInternalStatus(id));
    }
}
