
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.AuthResponse;
import com.getaneh.forexpulse.dto.LoginRequest;
import com.getaneh.forexpulse.dto.RegisterRequest;
import com.getaneh.forexpulse.dto.RegistrationResponse;
import com.getaneh.forexpulse.entity.User;
import com.getaneh.forexpulse.repository.UserRepository;
import com.getaneh.forexpulse.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final boolean registrationEnabled;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            @Value("${app.registration.enabled:true}") boolean registrationEnabled) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.registrationEnabled = registrationEnabled;
    }

    public RegistrationResponse register(RegisterRequest request) {

        if (!registrationEnabled) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Registration is disabled");
        }

        String username = request.getUsername().trim();
        String email = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByUsername(username)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Username is already taken");
        }

        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Email is already registered");
        }

        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPasswordHash(
                passwordEncoder.encode(request.getPassword()));
        user.setRole("USER");

        // New accounts require administrator approval.
        user.setEnabled(false);

        User savedUser = userRepository.save(user);

        // Never issue tokens to pending accounts.
        return new RegistrationResponse(
                "Registration successful. Your account is awaiting administrator approval.",
                savedUser.getUsername(),
                savedUser.getEmail(),
                "PENDING_APPROVAL"
        );
    }

    public LoginResult login(LoginRequest request) {

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getUsername(),
                        request.getPassword()));

        User user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Invalid username or password"));

        if (!user.isEnabled()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Account is awaiting administrator approval or is disabled");
        }

        String accessToken =
                jwtService.generateToken(user.getUsername());

        String refreshToken =
                refreshTokenService.createRefreshToken(user);

        AuthResponse response = new AuthResponse(
                accessToken,
                user.getUsername(),
                user.getEmail(),
                user.getRole());

        return new LoginResult(response, refreshToken);
    }

    public record LoginResult(
            AuthResponse response,
            String refreshToken) {
    }
}
