package com.finance.mvp.auth;

import java.util.UUID;

public record AuthenticatedUser(
    UUID userId,
    String email,
    UserRole role
) {
}
