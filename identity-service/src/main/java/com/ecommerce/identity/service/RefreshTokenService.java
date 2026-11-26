package com.ecommerce.identity.service;

import com.ecommerce.identity.config.JwtProperties;
import com.ecommerce.identity.domain.RefreshTokenEntity;
import com.ecommerce.identity.domain.UserEntity;
import com.ecommerce.identity.repository.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository repository;
    private final JwtProperties properties;
    private final SecureRandom secureRandom;

    public RefreshTokenService(RefreshTokenRepository repository, JwtProperties properties) {
        this.repository = repository;
        this.properties = properties;
        this.secureRandom = new SecureRandom();
    }

    public record TokenPair(RefreshTokenEntity entity, String rawToken) {}

    @Transactional
    public TokenPair createRefreshToken(UserEntity user) {
        String rawToken = generateSecureToken();
        String hash = hashToken(rawToken);

        Instant expiresAt = Instant.now().plusMillis(properties.getRefreshTokenExpirationMs());
        RefreshTokenEntity entity = new RefreshTokenEntity(UUID.randomUUID(), user, hash, expiresAt);
        repository.save(entity);

        return new TokenPair(entity, rawToken);
    }

    @Transactional
    public TokenPair rotateRefreshToken(String rawOldToken) {
        String hash = hashToken(rawOldToken);
        Optional<RefreshTokenEntity> tokenOpt = repository.findByTokenHash(hash);

        if (tokenOpt.isEmpty()) {
            throw new IllegalArgumentException("Invalid refresh token");
        }

        RefreshTokenEntity oldToken = tokenOpt.get();
        if (oldToken.isRevoked()) {
            // Possible token reuse attack - revoke all user tokens for security
            repository.deleteByUserId(oldToken.getUser().getId());
            throw new IllegalStateException("Revoked refresh token reuse detected");
        }

        if (oldToken.isExpired()) {
            throw new IllegalArgumentException("Expired refresh token");
        }

        // Revoke the old token
        oldToken.revoke();
        repository.save(oldToken);

        // Issue new rotating token
        return createRefreshToken(oldToken.getUser());
    }

    @Transactional
    public void revokeRefreshToken(String rawToken) {
        String hash = hashToken(rawToken);
        repository.findByTokenHash(hash).ifPresent(token -> {
            token.revoke();
            repository.save(token);
        });
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
