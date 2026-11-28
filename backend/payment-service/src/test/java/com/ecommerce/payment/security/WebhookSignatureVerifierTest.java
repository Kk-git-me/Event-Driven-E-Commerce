package com.ecommerce.payment.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WebhookSignatureVerifierTest {

    private WebhookSignatureVerifier verifier;
    private final String secret = "test-secret-key-for-hmac-sha256-32chars";

    @BeforeEach
    void setUp() {
        verifier = new WebhookSignatureVerifier(secret);
    }

    @Test
    @DisplayName("Should generate and verify HMAC-SHA256 signature correctly")
    void testValidSignature() {
        String payload = "{\"orderId\":\"12345\",\"amount\":100.00}";
        String signature = verifier.computeSignature(payload);

        assertNotNull(signature);
        assertTrue(verifier.verifySignature(payload, signature));
    }

    @Test
    @DisplayName("Should reject tampered payload or invalid signature")
    void testInvalidSignature() {
        String payload = "{\"orderId\":\"12345\",\"amount\":100.00}";
        String signature = verifier.computeSignature(payload);

        // Tamper with payload
        String tampered = "{\"orderId\":\"12345\",\"amount\":999.00}";
        assertFalse(verifier.verifySignature(tampered, signature));

        // Tampered signature
        assertFalse(verifier.verifySignature(payload, "invalid_signature"));
        assertFalse(verifier.verifySignature(payload, null));
    }
}
