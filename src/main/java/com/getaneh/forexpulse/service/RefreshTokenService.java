
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.RefreshToken;
import com.getaneh.forexpulse.entity.User;
import com.getaneh.forexpulse.repository.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final int TOKEN_BYTE_LENGTH = 32;

    private final RefreshTokenRepository refreshTokenRepository;
    private final Duration refreshExpiration;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            @Value("${app.jwt.refresh-expiration:30d}")
            Duration refreshExpiration) {

        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshExpiration = refreshExpiration;

        if (refreshExpiration.isZero() || refreshExpiration.isNegative()) {
            throw new IllegalArgumentException(
                    "Refresh-token expiration must be positive");
        }
    }

    /**
     * Creates a new refresh-token family for a user.
     * Only the SHA-256 hash is stored in the database.
     */
    @Transactional
    public String createRefreshToken(User user) {

        if (user == null || !user.isEnabled()) {
            throw new IllegalArgumentException(
                    "An enabled user is required");
        }

        String rawToken = generateSecureToken();

        RefreshToken refreshToken = new RefreshToken();

        refreshToken.setUser(user);
        refreshToken.setTokenHash(hashToken(rawToken));
        refreshToken.setFamilyId(UUID.randomUUID());
        refreshToken.setExpiresAt(
                OffsetDateTime.now(ZoneOffset.UTC)
                        .plus(refreshExpiration));

        refreshTokenRepository.save(refreshToken);

        return rawToken;
    }

    /**
     * Rotates an existing refresh token.
     *
     * Returns empty when the token is invalid, expired,
     * revoked, or belongs to a disabled account.
     *
     * Reuse of a previously rotated token revokes
     * the entire token family.
     */
    @Transactional
    public Optional<RotationResult> rotateRefreshToken(String rawToken) {

        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }

        String tokenHash = hashToken(rawToken);

        Optional<RefreshToken> optionalToken =
                refreshTokenRepository.findByTokenHashForUpdate(tokenHash);

        if (optionalToken.isEmpty()) {
            return Optional.empty();
        }

        RefreshToken currentToken = optionalToken.get();

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // Detect reuse of a token that was previously rotated.
        if (currentToken.getRevokedAt() != null) {

            if (currentToken.getReplacedBy() != null) {
                revokeFamily(
                        currentToken.getFamilyId(),
                        now,
                        "REUSE_DETECTED");
            }

            return Optional.empty();
        }

        // Reject expired tokens.
        if (!currentToken.getExpiresAt().isAfter(now)) {

            currentToken.setRevokedAt(now);
            currentToken.setRevocationReason("EXPIRED");

            refreshTokenRepository.save(currentToken);

            return Optional.empty();
        }

        User user = currentToken.getUser();

        // Disabled accounts cannot refresh authentication.
        if (!user.isEnabled()) {

            revokeFamily(
                    currentToken.getFamilyId(),
                    now,
                    "ACCOUNT_DISABLED");

            return Optional.empty();
        }

        // Generate the replacement token.
        String newRawToken = generateSecureToken();

        RefreshToken replacementToken = new RefreshToken();

        replacementToken.setUser(user);
        replacementToken.setFamilyId(currentToken.getFamilyId());
        replacementToken.setTokenHash(hashToken(newRawToken));
        replacementToken.setExpiresAt(
                now.plus(refreshExpiration));

        // Save replacement first to obtain its database ID.
        RefreshToken savedReplacement =
                refreshTokenRepository.saveAndFlush(replacementToken);

        // Revoke the old token and link its replacement.
        currentToken.setRevokedAt(now);
        currentToken.setRevocationReason("ROTATED");
        currentToken.setReplacedBy(savedReplacement);

        refreshTokenRepository.save(currentToken);

        return Optional.of(
                new RotationResult(newRawToken, user));
    }

    /**
     * Revokes all active refresh tokens in the
     * family associated with the supplied token.
     */
    @Transactional
    public void revokeRefreshToken(String rawToken) {

        if (rawToken == null || rawToken.isBlank()) {
            return;
        }

        String tokenHash = hashToken(rawToken);

        Optional<RefreshToken> optionalToken =
                refreshTokenRepository.findByTokenHashForUpdate(tokenHash);

        if (optionalToken.isEmpty()) {
            return;
        }

        RefreshToken token = optionalToken.get();

        revokeFamily(
                token.getFamilyId(),
                OffsetDateTime.now(ZoneOffset.UTC),
                "LOGOUT");
    }

    /**
     * Revokes every active token belonging to a family.
     */
    private void revokeFamily(
            UUID familyId,
            OffsetDateTime revokedAt,
            String reason) {

        List<RefreshToken> familyTokens =
                refreshTokenRepository.findAllByFamilyIdForUpdate(familyId);

        for (RefreshToken token : familyTokens) {

            if (token.getRevokedAt() == null) {

                token.setRevokedAt(revokedAt);
                token.setRevocationReason(reason);
            }
        }

        refreshTokenRepository.saveAll(familyTokens);
    }

    /**
     * Generates a cryptographically secure random token.
     */
    private String generateSecureToken() {

        byte[] randomBytes = new byte[TOKEN_BYTE_LENGTH];

        SECURE_RANDOM.nextBytes(randomBytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);
    }

    /**
     * Produces a SHA-256 hexadecimal hash.
     */
    private String hashToken(String rawToken) {

        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    rawToken.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 algorithm is unavailable",
                    exception);
        }
    }

    /**
     * Result of a successful refresh-token rotation.
     */
    public record RotationResult(
            String refreshToken,
            User user) {
    }
}
