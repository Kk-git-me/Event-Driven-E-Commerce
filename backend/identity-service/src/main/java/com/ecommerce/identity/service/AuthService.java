package com.ecommerce.identity.service;

import com.ecommerce.identity.config.JwtProperties;
import com.ecommerce.identity.domain.*;
import com.ecommerce.identity.repository.OAuthAccountRepository;
import com.ecommerce.identity.repository.UserCredentialsRepository;
import com.ecommerce.identity.repository.UserRepository;
import com.ecommerce.identity.web.dto.*;
import com.ecommerce.observability.ObservabilityMdc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final UserCredentialsRepository credentialsRepository;
    private final OAuthAccountRepository oauthAccountRepository;
    private final PasswordHashingService passwordHashingService;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final JwtProperties jwtProperties;

    public AuthService(UserRepository userRepository,
                       UserCredentialsRepository credentialsRepository,
                       OAuthAccountRepository oauthAccountRepository,
                       PasswordHashingService passwordHashingService,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       JwtProperties jwtProperties) {
        this.userRepository = userRepository;
        this.credentialsRepository = credentialsRepository;
        this.oauthAccountRepository = oauthAccountRepository;
        this.passwordHashingService = passwordHashingService;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.jwtProperties = jwtProperties;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedUsername = request.getUsername().trim().toLowerCase();
        String normalizedName = request.getName().trim();
        String normalizedEmail = request.getEmail() != null && !request.getEmail().isBlank()
                ? request.getEmail().trim().toLowerCase() : null;

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new IllegalArgumentException("Username '" + normalizedUsername + "' is already taken");
        }

        if (normalizedEmail != null && userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new IllegalArgumentException("Email '" + normalizedEmail + "' is already registered");
        }

        // 1. Create and persist UserEntity
        UserEntity user = new UserEntity(
                UUID.randomUUID(),
                normalizedUsername,
                normalizedName,
                normalizedEmail,
                request.getUserType(),
                UserStatus.ACTIVE
        );
        user = userRepository.save(user);

        // 2. Hash password with Argon2id and persist UserCredentialsEntity
        String passwordHash = passwordHashingService.hashPassword(request.getPassword());
        UserCredentialsEntity credentials = new UserCredentialsEntity(
                UUID.randomUUID(),
                user,
                passwordHash,
                "ARGON2ID"
        );
        credentialsRepository.save(credentials);

        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "auth.registered",
                ObservabilityMdc.USER_ID, user.getId().toString(),
                ObservabilityMdc.USER_ROLE, "ROLE_" + user.getUserType().name()))) {
            log.info("Registered new account: userId={} userType={}", user.getId(), user.getUserType());
        }

        // 3. Issue tokens
        return createAuthResponse(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String normalizedUsername = request.getUsername().trim().toLowerCase();

        UserEntity user = userRepository.findByUsername(normalizedUsername)
                .orElseThrow(() -> {
                    try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.login.failed")) {
                        log.warn("Login failed: unknown username");
                    }
                    return new BadCredentialsException("Invalid username or password");
                });

        UserCredentialsEntity credentials = credentialsRepository.findByUserId(user.getId())
                .orElseThrow(() -> {
                    try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.login.failed")) {
                        log.warn("Login failed: credentials missing for userId={}", user.getId());
                    }
                    return new BadCredentialsException("Invalid username or password");
                });

        if (!passwordHashingService.matches(request.getPassword(), credentials.getPasswordHash())) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "auth.login.failed",
                    ObservabilityMdc.USER_ID, user.getId().toString()))) {
                log.warn("Login failed: invalid password for userId={}", user.getId());
            }
            throw new BadCredentialsException("Invalid username or password");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                    ObservabilityMdc.EVENT_ACTION, "auth.login.failed",
                    ObservabilityMdc.USER_ID, user.getId().toString()))) {
                log.warn("Login blocked for userId={} status={}", user.getId(), user.getStatus());
            }
            throw new IllegalStateException("Account is " + user.getStatus());
        }

        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                ObservabilityMdc.EVENT_ACTION, "auth.login.succeeded",
                ObservabilityMdc.USER_ID, user.getId().toString(),
                ObservabilityMdc.USER_ROLE, "ROLE_" + user.getUserType().name()))) {
            if (!ObservabilityMdc.isRedactionEnabled()) {
                log.info("Login succeeded: userId={} username={} email={} userType={}",
                        user.getId(), user.getUsername(), user.getEmail(), user.getUserType());
            } else {
                log.info("Login succeeded: userId={} userType={}", user.getId(), user.getUserType());
            }
        }

        return createAuthResponse(user);
    }

    @Transactional
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        RefreshTokenService.TokenPair newTokens = refreshTokenService.rotateRefreshToken(request.getRefreshToken());
        UserEntity user = newTokens.entity().getUser();

        String accessToken = jwtService.generateAccessToken(user);
        return new AuthResponse(
                accessToken,
                newTokens.rawToken(),
                jwtProperties.getAccessTokenExpirationMs(),
                UserResponse.fromEntity(user)
        );
    }

    @Transactional
    public void logout(LogoutRequest request) {
        refreshTokenService.revokeRefreshToken(request.getRefreshToken());
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.logout")) {
            log.info("Refresh token revoked on logout");
        }
    }

    @Transactional
    public AuthResponse handleGoogleOAuthSuccess(String providerUserId, String email, String name) {
        // Find existing OAuth account by provider and subject (sub)
        Optional<OAuthAccountEntity> existingAccount = oauthAccountRepository
                .findByProviderAndProviderUserId("GOOGLE", providerUserId);

        if (existingAccount.isPresent()) {
            UserEntity user = existingAccount.get().getUser();
            return createAuthResponse(user);
        }

        // Account doesn't exist yet - require onboarding with userType
        throw new GoogleOnboardingRequiredException(providerUserId, email, name);
    }

    @Transactional
    public AuthResponse completeGoogleOnboarding(GoogleOnboardingRequest request, String providerUserId, String email, String name) {
        Optional<OAuthAccountEntity> existingAccount = oauthAccountRepository
                .findByProviderAndProviderUserId("GOOGLE", providerUserId);

        if (existingAccount.isPresent()) {
            return createAuthResponse(existingAccount.get().getUser());
        }

        String username = request.getUsername() != null && !request.getUsername().isBlank()
                ? request.getUsername().trim().toLowerCase()
                : "user_" + UUID.randomUUID().toString().substring(0, 8);

        if (userRepository.existsByUsername(username)) {
            username = username + "_" + UUID.randomUUID().toString().substring(0, 4);
        }

        UserEntity user = new UserEntity(
                UUID.randomUUID(),
                username,
                name != null ? name : username,
                email,
                request.getUserType(),
                UserStatus.ACTIVE
        );
        user = userRepository.save(user);

        OAuthAccountEntity oauthAccount = new OAuthAccountEntity(
                UUID.randomUUID(),
                user,
                "GOOGLE",
                providerUserId,
                email
        );
        oauthAccountRepository.save(oauthAccount);

        return createAuthResponse(user);
    }

    private AuthResponse createAuthResponse(UserEntity user) {
        String accessToken = jwtService.generateAccessToken(user);
        RefreshTokenService.TokenPair refreshToken = refreshTokenService.createRefreshToken(user);

        return new AuthResponse(
                accessToken,
                refreshToken.rawToken(),
                jwtProperties.getAccessTokenExpirationMs(),
                UserResponse.fromEntity(user)
        );
    }

    public static class GoogleOnboardingRequiredException extends RuntimeException {
        private final String providerUserId;
        private final String email;
        private final String name;

        public GoogleOnboardingRequiredException(String providerUserId, String email, String name) {
            super("Google onboarding required: Please select BUYER or SELLER role");
            this.providerUserId = providerUserId;
            this.email = email;
            this.name = name;
        }

        public String getProviderUserId() {
            return providerUserId;
        }

        public String getEmail() {
            return email;
        }

        public String getName() {
            return name;
        }
    }
}
