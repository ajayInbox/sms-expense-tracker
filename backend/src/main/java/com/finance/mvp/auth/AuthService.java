package com.finance.mvp.auth;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.LoginRequest;
import com.finance.mvp.auth.AuthDtos.LogoutRequest;
import com.finance.mvp.auth.AuthDtos.RefreshRequest;
import com.finance.mvp.auth.AuthDtos.RefreshResponse;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.auth.AuthDtos.UserDto;
import com.finance.mvp.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;

    public AuthService(
        UserRepository userRepository,
        RefreshTokenRepository refreshTokenRepository,
        PasswordEncoder passwordEncoder,
        JwtService jwtService,
        JwtProperties jwtProperties
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "An account with this email already exists");
        }

        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setFullName(request.fullName().trim());
        user.setRole(UserRole.USER);
        user = userRepository.save(user);

        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = issueRefreshToken(user.getId());
        return new AuthResponse(accessToken, refreshToken, jwtService.getAccessTokenTtlSeconds(), UserDto.from(user));
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail)
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
        }

        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = issueRefreshToken(user.getId());
        return new AuthResponse(accessToken, refreshToken, jwtService.getAccessTokenTtlSeconds(), UserDto.from(user));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public RefreshResponse refresh(RefreshRequest request) {
        String tokenHash = sha256Hex(request.refreshToken().trim());
        Instant now = Instant.now();
        int revokedCount = refreshTokenRepository.revokeIfActive(tokenHash, now);
        if (revokedCount == 0) {
            refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(existing -> {
                if (existing.isRevoked()) {
                    refreshTokenRepository.revokeAllByUserId(existing.getUserId());
                }
            });
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is expired, revoked, or invalid");
        }

        RefreshTokenEntity existing = refreshTokenRepository.findByTokenHash(tokenHash)
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is invalid"));

        UserEntity user = userRepository.findById(existing.getUserId())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "User no longer exists"));

        String newAccessToken = jwtService.generateAccessToken(user);
        String newRefreshToken = issueRefreshToken(user.getId());
        return new RefreshResponse(newAccessToken, newRefreshToken, jwtService.getAccessTokenTtlSeconds());
    }

    @Transactional
    public void logout(AuthenticatedUser currentUser, LogoutRequest request) {
        String tokenHash = sha256Hex(request.refreshToken().trim());
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(token -> {
            if (token.getUserId().equals(currentUser.userId()) && !token.isRevoked()) {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional
    public int logoutAll(AuthenticatedUser currentUser) {
        return refreshTokenRepository.revokeAllByUserId(currentUser.userId());
    }

    @Transactional
    public int purgeStaleRefreshTokens() {
        Instant cutoff = Instant.now().minus(jwtProperties.refreshTokenCleanupRetentionDays(), ChronoUnit.DAYS);
        int deleted = refreshTokenRepository.deleteExpiredOrRevokedBefore(cutoff);
        if (deleted > 0) {
            log.info("Purged {} stale refresh token(s) older than {}", deleted, cutoff);
        }
        return deleted;
    }

    @Transactional(readOnly = true)
    public UserDto getCurrentUser(AuthenticatedUser currentUser) {
        UserEntity user = userRepository.findById(currentUser.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
        return UserDto.from(user);
    }

    private String issueRefreshToken(UUID userId) {
        byte[] randomBytes = new byte[48];
        SECURE_RANDOM.nextBytes(randomBytes);
        String opaqueToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setId(UUID.randomUUID());
        entity.setUserId(userId);
        entity.setTokenHash(sha256Hex(opaqueToken));
        entity.setExpiresAt(Instant.now().plusSeconds(jwtService.getRefreshTokenTtlSeconds()));
        entity.setRevoked(false);
        refreshTokenRepository.save(entity);

        return opaqueToken;
    }

    static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
