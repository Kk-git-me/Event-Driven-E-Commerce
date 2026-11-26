package com.ecommerce.identity.web.dto;

import com.ecommerce.identity.domain.UserEntity;
import com.ecommerce.identity.domain.UserType;

import java.util.UUID;

public class UserResponse {

    private UUID id;
    private String username;
    private String name;
    private String email;
    private UserType userType;

    public UserResponse() {
    }

    public UserResponse(UUID id, String username, String name, String email, UserType userType) {
        this.id = id;
        this.username = username;
        this.name = name;
        this.email = email;
        this.userType = userType;
    }

    public static UserResponse fromEntity(UserEntity user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getName(),
                user.getEmail(),
                user.getUserType()
        );
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public UserType getUserType() {
        return userType;
    }

    public void setUserType(UserType userType) {
        this.userType = userType;
    }
}
