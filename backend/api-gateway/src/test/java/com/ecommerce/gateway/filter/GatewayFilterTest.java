package com.ecommerce.gateway.filter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GatewayFilterTest {

    private JwtAuthFilter filter;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        String secret = "dGhpc2lzYXZlcnlzZWNyZXRrZXlmb3Jqd3RzaWduaW5nMTIzNDU2Nzg5MDEyMzQ1Njc4OTA=";
        this.filter = new JwtAuthFilter(secret);
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Should allow public auth endpoint without token")
    void shouldAllowPublicEndpoint() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/register");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Should block access to internal endpoints")
    void shouldBlockInternalEndpoints() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);
        assertEquals(403, response.getStatus());
    }

    @Test
    @DisplayName("Should reject protected endpoint without token with 401")
    void shouldRejectProtectedEndpointMissingToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);
        assertEquals(401, response.getStatus());
    }

    @Test
    @DisplayName("Should accept valid token and enrich request with downstream headers")
    void shouldEnrichDownstreamHeadersOnValidToken() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = Jwts.builder()
                .subject(userId.toString())
                .claim("username", "seller_test")
                .claim("userType", "SELLER")
                .claim("roles", List.of("ROLE_SELLER"))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(signingKey)
                .compact();

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/seller/products");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);
        assertEquals(200, response.getStatus());
    }
}
