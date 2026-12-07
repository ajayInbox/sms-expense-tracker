package com.finance.mvp.auth;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RefreshTokenCleanupJob {

    private final AuthService authService;

    public RefreshTokenCleanupJob(AuthService authService) {
        this.authService = authService;
    }

    @Scheduled(cron = "${app.jwt.refresh-token-cleanup-cron:0 0 3 * * *}")
    public void cleanupStaleRefreshTokens() {
        authService.purgeStaleRefreshTokens();
    }
}
