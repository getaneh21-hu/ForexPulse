
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.AuthResponse;
import com.getaneh.forexpulse.dto.LoginRequest;
import com.getaneh.forexpulse.dto.RegisterRequest;
import com.getaneh.forexpulse.dto.RegistrationResponse;
import com.getaneh.forexpulse.entity.User;
import com.getaneh.forexpulse.security.JwtService;
import com.getaneh.forexpulse.service.AuthService;
import com.getaneh.forexpulse.service.RefreshTokenService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String REFRESH_COOKIE = "FOREXPULSE_REFRESH";
    private static final String COOKIE_PATH = "/api/auth";

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;
    private final Duration refreshExpiration;
    private final boolean cookieSecure;
    private final String cookieSameSite;

    public AuthController(
            AuthService authService,
            RefreshTokenService refreshTokenService,
            JwtService jwtService,
            @Value("${app.jwt.refresh-expiration:7d}") Duration refreshExpiration,
            @Value("${app.auth.cookie.secure:false}") boolean cookieSecure,
            @Value("${app.auth.cookie.same-site:Lax}") String cookieSameSite) {

        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
        this.refreshExpiration = refreshExpiration;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = cookieSameSite;
    }

    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> register(
            @Valid @RequestBody RegisterRequest request) {

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request) {

        AuthService.LoginResult result = authService.login(request);

        ResponseCookie cookie =
                createRefreshCookie(result.refreshToken());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(result.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @Parameter(
                    name = "X-XSRF-TOKEN",
                    description = "CSRF token returned by GET /api/auth/csrf",
                    in = ParameterIn.HEADER,
                    required = true
            )
            @RequestHeader("X-XSRF-TOKEN") String csrfHeader,

            @CookieValue(
                    name = REFRESH_COOKIE,
                    required = false)
            String refreshToken) {

        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Refresh token is missing");
        }

        RefreshTokenService.RotationResult result =
                refreshTokenService.rotateRefreshToken(refreshToken)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "Refresh token is invalid, expired, or revoked"));

        User user = result.user();

        String accessToken =
                jwtService.generateToken(user.getUsername());

        AuthResponse response = new AuthResponse(
                accessToken,
                user.getUsername(),
                user.getEmail(),
                user.getRole());

        ResponseCookie cookie =
                createRefreshCookie(result.refreshToken());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Parameter(
                    name = "X-XSRF-TOKEN",
                    description = "CSRF token returned by GET /api/auth/csrf",
                    in = ParameterIn.HEADER,
                    required = true
            )
            @RequestHeader("X-XSRF-TOKEN") String csrfHeader,

            @CookieValue(
                    name = REFRESH_COOKIE,
                    required = false)
            String refreshToken) {

        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenService.revokeRefreshToken(refreshToken);
        }

        ResponseCookie clearedCookie = createRefreshCookie("")
                .mutate()
                .maxAge(Duration.ZERO)
                .build();

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearedCookie.toString())
                .build();
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(
            @Parameter(hidden = true) CsrfToken csrfToken) {

        return Map.of(
                "headerName", csrfToken.getHeaderName(),
                "parameterName", csrfToken.getParameterName(),
                "token", csrfToken.getToken()
        );
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, String>> me(
            Authentication authentication) {

        String role = authentication.getAuthorities()
                .stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority.startsWith("ROLE_"))
                .findFirst()
                .orElse("ROLE_USER");

        return ResponseEntity.ok(Map.of(
                "username", authentication.getName(),
                "role", role
        ));
    }

    private ResponseCookie createRefreshCookie(String value) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path(COOKIE_PATH)
                .sameSite(cookieSameSite)
                .maxAge(
                        value.isBlank()
                                ? Duration.ZERO
                                : refreshExpiration)
                .build();
    }
}
