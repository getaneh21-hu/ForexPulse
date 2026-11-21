
package com.getaneh.forexpulse.dto;

public class AuthResponse {

    private String token;
    private String tokenType;
    private String username;
    private String email;

    public AuthResponse(String token, String username, String email) {
        this.token = token;
        this.tokenType = "Bearer";
        this.username = username;
        this.email = email;
    }

    public String getToken() {
        return token;
    }

    public String getTokenType() {
        return tokenType;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }
}

