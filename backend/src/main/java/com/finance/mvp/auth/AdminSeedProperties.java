package com.finance.mvp.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.admin")
public record AdminSeedProperties(
    boolean seedEnabled,
    String email,
    String password,
    String fullName
) {
}
