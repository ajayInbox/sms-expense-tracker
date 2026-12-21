package com.finance.mvp.auth;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    @Test
    void rejectsBlankShortDefaultDevSecretOutsideNonProdAndInvalidTtls() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        assertThatThrownBy(() -> new JwtService(new JwtProperties("", 900, 3600, 7), prodEnv))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("must not be blank");

        assertThatThrownBy(() -> new JwtService(new JwtProperties("too-short", 900, 3600, 7), prodEnv))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("at least 32 bytes");

        assertThatThrownBy(() -> new JwtService(new JwtProperties(JwtService.DEV_DEFAULT_SECRET, 900, 3600, 7), prodEnv))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("default dev placeholder");

        String strongSecret = "a-strong-random-production-secret-at-least-32-bytes";
        assertThatThrownBy(() -> new JwtService(new JwtProperties(strongSecret, 0, 3600, 7), prodEnv))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("positive");
    }

    @Test
    void allowsDevDefaultInTestProfileAndRejectsTokensMissingClaimsGracefully() throws Exception {
        MockEnvironment devEnv = new MockEnvironment();
        devEnv.setActiveProfiles("test");

        JwtService service = new JwtService(new JwtProperties(JwtService.DEV_DEFAULT_SECRET, 900, 3600, 7), devEnv);

        byte[] keyBytes = MessageDigest.getInstance("SHA-256")
            .digest(JwtService.DEV_DEFAULT_SECRET.getBytes(StandardCharsets.UTF_8));
        String tokenMissingClaims = Jwts.builder()
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plusSeconds(60)))
            .signWith(Keys.hmacShaKeyFor(keyBytes))
            .compact();

        assertThat(service.parseAccessToken(tokenMissingClaims)).isEmpty();
    }
}
