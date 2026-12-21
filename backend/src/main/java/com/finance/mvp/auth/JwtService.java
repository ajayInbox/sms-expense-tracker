package com.finance.mvp.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class JwtService {

    static final String DEV_DEFAULT_SECRET = "dev-only-change-this-secret-key-at-least-32-bytes-long";
    private static final int MIN_SECRET_BYTES = 32;
    private static final Set<String> NON_PROD_PROFILES = Set.of("dev", "local", "test");

    private final SecretKey secretKey;
    private final JwtProperties properties;

    public JwtService(JwtProperties properties, Environment environment) {
        validateProperties(properties, environment);
        this.properties = properties;
        this.secretKey = Keys.hmacShaKeyFor(sha256Bytes(properties.secret()));
    }

    private static void validateProperties(JwtProperties properties, Environment environment) {
        if (properties == null || properties.secret() == null || properties.secret().isBlank()) {
            throw new IllegalStateException("app.jwt.secret (JWT_SECRET) must not be blank");
        }
        byte[] secretBytes = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("app.jwt.secret (JWT_SECRET) must be at least 32 bytes long");
        }
        boolean isNonProd = Arrays.stream(environment.getActiveProfiles())
            .anyMatch(NON_PROD_PROFILES::contains);
        if (!isNonProd && DEV_DEFAULT_SECRET.equals(properties.secret())) {
            throw new IllegalStateException(
                "app.jwt.secret (JWT_SECRET) must not use the default dev placeholder outside dev/local/test profiles"
            );
        }
        if (properties.accessTokenTtlSeconds() <= 0 || properties.refreshTokenTtlSeconds() <= 0) {
            throw new IllegalStateException("JWT access and refresh token TTLs must be positive");
        }
    }

    public String generateAccessToken(UserEntity user) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(properties.accessTokenTtlSeconds());
        return Jwts.builder()
            .subject(user.getId().toString())
            .claim("email", user.getEmail())
            .claim("role", user.getRole().name())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiry))
            .signWith(secretKey)
            .compact();
    }

    public Optional<AuthenticatedUser> parseAccessToken(String token) {
        try {
            Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
            UUID userId = claims.getSubject() != null ? UUID.fromString(claims.getSubject()) : null;
            String email = claims.get("email", String.class);
            String roleStr = claims.get("role", String.class);
            if (userId == null || email == null || roleStr == null) {
                return Optional.empty();
            }
            UserRole role = UserRole.valueOf(roleStr);
            return Optional.of(new AuthenticatedUser(userId, email, role));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public long getAccessTokenTtlSeconds() {
        return properties.accessTokenTtlSeconds();
    }

    public long getRefreshTokenTtlSeconds() {
        return properties.refreshTokenTtlSeconds();
    }

    private static byte[] sha256Bytes(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
