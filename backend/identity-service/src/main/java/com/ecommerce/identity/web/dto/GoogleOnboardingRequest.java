package com.ecommerce.identity.web.dto;

import com.ecommerce.identity.domain.UserType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class GoogleOnboardingRequest {

    @NotBlank(message = "ID token / onboarding token cannot be blank")
    private String idToken;

    @NotNull(message = "User type must be BUYER or SELLER")
    private UserType userType;

    @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
    private String username;

    public GoogleOnboardingRequest() {
    }

    public GoogleOnboardingRequest(String idToken, UserType userType, String username) {
        this.idToken = idToken;
        this.userType = userType;
        this.username = username;
    }

    public String getIdToken() {
        return idToken;
    }

    public void setIdToken(String idToken) {
        this.idToken = idToken;
    }

    public UserType getUserType() {
        return userType;
    }

    public void setUserType(UserType userType) {
        this.userType = userType;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }
}
