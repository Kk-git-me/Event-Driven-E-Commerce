package com.ecommerce.identity.web;

import com.ecommerce.identity.domain.UserEntity;
import com.ecommerce.identity.repository.UserRepository;
import com.ecommerce.identity.web.dto.UserResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser(
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            Authentication authentication) {

        UUID userId = null;
        if (headerUserId != null && !headerUserId.isBlank()) {
            userId = UUID.fromString(headerUserId);
        } else if (authentication != null && authentication.getPrincipal() instanceof String principalStr) {
            try {
                userId = UUID.fromString(principalStr);
            } catch (IllegalArgumentException ignored) {
            }
        }

        if (userId == null) {
            return ResponseEntity.status(401).build();
        }

        return userRepository.findById(userId)
                .map(UserResponse::fromEntity)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
