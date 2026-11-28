package com.ecommerce.identity.web;

import com.ecommerce.identity.service.AuthService;
import com.ecommerce.identity.service.JwtService;
import com.ecommerce.identity.web.dto.*;
import io.jsonwebtoken.Claims;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final JwtService jwtService;

    public AuthController(AuthService authService, JwtService jwtService) {
        this.authService = authService;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        AuthResponse response = authService.refreshToken(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/oauth/google/onboard")
    public ResponseEntity<AuthResponse> completeGoogleOnboarding(
            @Valid @RequestBody GoogleOnboardingRequest request) {
        // In real flow, idToken is verified. For local/test onboarding, we decode or extract claims
        Claims claims = jwtService.parseClaims(request.getIdToken());
        String sub = claims.getSubject();
        String email = claims.get("email", String.class);
        String name = claims.get("name", String.class);

        AuthResponse response = authService.completeGoogleOnboarding(request, sub, email, name);
        return ResponseEntity.ok(response);
    }
}
