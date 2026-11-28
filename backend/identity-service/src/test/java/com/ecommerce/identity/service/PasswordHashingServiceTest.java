package com.ecommerce.identity.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHashingServiceTest {

    private PasswordHashingService hashingService;

    @BeforeEach
    void setUp() {
        hashingService = new PasswordHashingService();
    }

    @Test
    @DisplayName("Should hash password with Argon2id and verify match")
    void shouldHashAndVerifyPassword() {
        String rawPassword = "P@ssw0rdSecure123!";
        String hash = hashingService.hashPassword(rawPassword);

        assertNotNull(hash);
        assertTrue(hash.startsWith("$argon2id$"));
        assertTrue(hashingService.matches(rawPassword, hash));
        assertFalse(hashingService.matches("WrongPassword", hash));
    }

    @Test
    @DisplayName("Should produce different salts and hashes for same password")
    void shouldProduceDistinctSalts() {
        String password = "ConsistentPassword123";
        String hash1 = hashingService.hashPassword(password);
        String hash2 = hashingService.hashPassword(password);

        assertNotEquals(hash1, hash2);
        assertTrue(hashingService.matches(password, hash1));
        assertTrue(hashingService.matches(password, hash2));
    }
}
