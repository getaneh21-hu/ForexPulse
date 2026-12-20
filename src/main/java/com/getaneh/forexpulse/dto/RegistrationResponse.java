package com.getaneh.forexpulse.dto;

public class RegistrationResponse {

    private final String message;
    private final String username;
    private final String email;
    private final String status;

    public RegistrationResponse(
            String message,
            String username,
            String email,
            String status) {

        this.message = message;
        this.username = username;
        this.email = email;
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public String getStatus() {
        return status;
    }
}