package com.ecommerce.identity.service;

import com.ecommerce.identity.config.JwtProperties;
import com.ecommerce.identity.domain.UserEntity;
import com.ecommerce.identity.domain.UserStatus;
import com.ecommerce.identity.domain.UserType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;
    private UserEntity user;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties();
        props.setSecret("dGhpc2lzYXZlcnlzZWNyZXRrZXlmb3Jqd3RzaWduaW5nMTIzNDU2Nzg5MDEyMzQ1Njc4OTA=");
        props.setAccessTokenExpirationMs(900000);
        props.setIssuer("test-issuer");

        jwtService = new JwtService(props);

        user = new UserEntity(
                UUID.randomUUID(),
                "seller_john",
                "John Seller",
                "john@example.com",
                UserType.SELLER,
                UserStatus.ACTIVE
        );
    }

    @Test
    @DisplayName("Should generate valid JWT with user claims")
    void shouldGenerateAndValidateToken() {
        String token = jwtService.generateAccessToken(user);

        assertNotNull(token);
        assertTrue(jwtService.validateToken(token));
        assertEquals(user.getId(), jwtService.extractUserId(token));
        assertEquals("seller_john", jwtService.extractUsername(token));
        assertEquals("SELLER", jwtService.extractUserType(token));
    }

    @Test
    @DisplayName("Should reject invalid token")
    void shouldRejectTamperedToken() {
        String token = jwtService.generateAccessToken(user);
        String tampered = token + "corrupt";

        assertFalse(jwtService.validateToken(tampered));
    }
}
