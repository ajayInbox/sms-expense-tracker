package com.finance.mvp.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 128) String password,
        @NotBlank @Size(max = 120) String fullName
    ) {
    }

    public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password
    ) {
    }

    public record RefreshRequest(
        @NotBlank String refreshToken
    ) {
    }

    public record LogoutRequest(
        @NotBlank String refreshToken
    ) {
    }

    public record UserDto(
        UUID id,
        String email,
        String fullName,
        UserRole role
    ) {
        public static UserDto from(UserEntity entity) {
            return new UserDto(entity.getId(), entity.getEmail(), entity.getFullName(), entity.getRole());
        }
    }

    public record AuthResponse(
        String accessToken,
        String refreshToken,
        long expiresInSeconds,
        UserDto user
    ) {
    }

    public record RefreshResponse(
        String accessToken,
        String refreshToken,
        long expiresInSeconds
    ) {
    }
}
