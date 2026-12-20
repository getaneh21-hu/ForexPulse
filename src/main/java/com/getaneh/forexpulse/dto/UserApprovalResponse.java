package com.getaneh.forexpulse.dto;

import com.getaneh.forexpulse.entity.User;

import java.time.OffsetDateTime;

public class UserApprovalResponse {

    private final Long id;
    private final String username;
    private final String email;
    private final String role;
    private final boolean enabled;
    private final OffsetDateTime createdAt;

    public UserApprovalResponse(User user) {
        this.id = user.getId();
        this.username = user.getUsername();
        this.email = user.getEmail();
        this.role = user.getRole();
        this.enabled = user.isEnabled();
        this.createdAt = user.getCreatedAt();
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public String getRole() {
        return role;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}