package com.finance.mvp.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(
    String secret,
    long accessTokenTtlSeconds,
    long refreshTokenTtlSeconds,
    long refreshTokenCleanupRetentionDays
) {
    public JwtProperties {
        if (refreshTokenCleanupRetentionDays <= 0) {
            refreshTokenCleanupRetentionDays = 7L;
        }
    }
}
