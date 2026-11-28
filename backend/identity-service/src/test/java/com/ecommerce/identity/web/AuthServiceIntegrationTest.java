package com.ecommerce.identity.web;

import com.ecommerce.identity.IdentityServiceApplication;
import com.ecommerce.identity.domain.UserType;
import com.ecommerce.identity.service.AuthService;
import com.ecommerce.identity.web.dto.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = IdentityServiceApplication.class)
@ActiveProfiles("test")
@Transactional
class AuthServiceIntegrationTest {

    @Autowired
    private AuthService authService;

    @Test
    @DisplayName("Should register BUYER and return valid tokens")
    void shouldRegisterBuyerSuccessfully() {
        RegisterRequest request = new RegisterRequest(
                "buyer_alice",
                "Alice Buyer",
                "alice@example.com",
                "SecurePassword123!",
                UserType.BUYER
        );

        AuthResponse response = authService.register(request);

        assertNotNull(response);
        assertNotNull(response.getAccessToken());
        assertNotNull(response.getRefreshToken());
        assertEquals("buyer_alice", response.getUser().getUsername());
        assertEquals(UserType.BUYER, response.getUser().getUserType());
    }

    @Test
    @DisplayName("Should register SELLER and login with valid password")
    void shouldRegisterAndLoginSeller() {
        RegisterRequest registerReq = new RegisterRequest(
                "seller_bob",
                "Bob Seller",
                "bob@example.com",
                "SellerPass1234!",
                UserType.SELLER
        );
        authService.register(registerReq);

        LoginRequest loginReq = new LoginRequest("seller_bob", "SellerPass1234!");
        AuthResponse loginRes = authService.login(loginReq);

        assertNotNull(loginRes.getAccessToken());
        assertEquals(UserType.SELLER, loginRes.getUser().getUserType());
    }

    @Test
    @DisplayName("Should reject login with wrong password")
    void shouldRejectInvalidCredentials() {
        RegisterRequest registerReq = new RegisterRequest(
                "buyer_charlie",
                "Charlie Buyer",
                "charlie@example.com",
                "CorrectPassword123!",
                UserType.BUYER
        );
        authService.register(registerReq);

        LoginRequest badLogin = new LoginRequest("buyer_charlie", "WrongPassword999!");
        assertThrows(BadCredentialsException.class, () -> authService.login(badLogin));
    }

    @Test
    @DisplayName("Should rotate refresh token on refresh request")
    void shouldRotateRefreshToken() {
        RegisterRequest registerReq = new RegisterRequest(
                "buyer_david",
                "David Buyer",
                "david@example.com",
                "PasswordDavid123!",
                UserType.BUYER
        );
        AuthResponse initial = authService.register(registerReq);

        RefreshTokenRequest refreshReq = new RefreshTokenRequest(initial.getRefreshToken());
        AuthResponse rotated = authService.refreshToken(refreshReq);

        assertNotNull(rotated.getAccessToken());
        assertNotNull(rotated.getRefreshToken());
        assertNotEquals(initial.getRefreshToken(), rotated.getRefreshToken());
    }
}
