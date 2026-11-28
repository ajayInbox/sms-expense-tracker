package com.finance.mvp;

import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.LoginRequest;
import com.finance.mvp.auth.AuthDtos.LogoutRequest;
import com.finance.mvp.auth.AuthDtos.RefreshRequest;
import com.finance.mvp.auth.AuthDtos.RefreshResponse;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.auth.AuthDtos.UserDto;
import com.finance.mvp.auth.UserRole;
import com.finance.mvp.common.ApiError;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuthLifecycleIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywaySeedsApplyAndFullAuthLifecycleSucceeds() {
        // 1. Verify Flyway migrations V1, V2, V3 applied cleanly
        Integer categoryCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM categories WHERE is_system = TRUE", Integer.class);
        Integer ruleCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM parser_rules WHERE is_active = TRUE", Integer.class);
        assertThat(categoryCount).isEqualTo(9);
        assertThat(ruleCount).isGreaterThanOrEqualTo(15);

        // 2. Unauthenticated call to protected endpoint returns 401 ApiError
        ResponseEntity<ApiError> unauthMe = restTemplate.getForEntity("/api/v1/auth/me", ApiError.class);
        assertThat(unauthMe.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unauthMe.getBody()).isNotNull();
        assertThat(unauthMe.getBody().code()).isEqualTo("UNAUTHORIZED");

        // 3. Register user -> 201 Created
        String email = "alice-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> registerResp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "Alice Test"),
            AuthResponse.class
        );
        assertThat(registerResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(registerResp.getBody()).isNotNull();
        assertThat(registerResp.getBody().accessToken()).isNotBlank();
        assertThat(registerResp.getBody().refreshToken()).isNotBlank();
        assertThat(registerResp.getBody().user().role()).isEqualTo(UserRole.USER);

        // 4. Duplicate registration -> 409 Conflict
        ResponseEntity<ApiError> dupResp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "Alice Dup"),
            ApiError.class
        );
        assertThat(dupResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 5. Login -> 200 OK
        ResponseEntity<AuthResponse> loginResp = restTemplate.postForEntity(
            "/api/v1/auth/login",
            new LoginRequest(email, "Password123!"),
            AuthResponse.class
        );
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        AuthResponse loginBody = loginResp.getBody();
        assertThat(loginBody).isNotNull();

        // 6. Access protected endpoint /api/v1/auth/me with Bearer token
        HttpHeaders authHeaders = new HttpHeaders();
        authHeaders.setBearerAuth(loginBody.accessToken());
        ResponseEntity<UserDto> meResp = restTemplate.exchange(
            "/api/v1/auth/me",
            HttpMethod.GET,
            new HttpEntity<>(authHeaders),
            UserDto.class
        );
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody()).isNotNull();
        assertThat(meResp.getBody().email()).isEqualTo(email);

        // 7. Refresh rotates refresh token -> 200 OK
        ResponseEntity<RefreshResponse> refreshResp = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(loginBody.refreshToken()),
            RefreshResponse.class
        );
        assertThat(refreshResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        RefreshResponse refreshed = refreshResp.getBody();
        assertThat(refreshed).isNotNull();
        assertThat(refreshed.refreshToken()).isNotEqualTo(loginBody.refreshToken());

        // 8. Reusing rotated (revoked) refresh token -> 401 Unauthorized
        ResponseEntity<ApiError> reusedResp = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(loginBody.refreshToken()),
            ApiError.class
        );
        assertThat(reusedResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 9. Logout revokes new refresh token -> 204 No Content
        HttpHeaders refreshedHeaders = new HttpHeaders();
        refreshedHeaders.setBearerAuth(refreshed.accessToken());
        ResponseEntity<Void> logoutResp = restTemplate.exchange(
            "/api/v1/auth/logout",
            HttpMethod.POST,
            new HttpEntity<>(new LogoutRequest(refreshed.refreshToken()), refreshedHeaders),
            Void.class
        );
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // 10. Refreshing with logged-out token fails -> 401
        ResponseEntity<ApiError> afterLogoutRefresh = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            new RefreshRequest(refreshed.refreshToken()),
            ApiError.class
        );
        assertThat(afterLogoutRefresh.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void seededAdminUserCanLogin() {
        ResponseEntity<AuthResponse> adminLogin = restTemplate.postForEntity(
            "/api/v1/auth/login",
            new LoginRequest("admin@financetracker.local", "AdminPass123!"),
            AuthResponse.class
        );
        assertThat(adminLogin.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(adminLogin.getBody()).isNotNull();
        assertThat(adminLogin.getBody().user().role()).isEqualTo(UserRole.ADMIN);
    }
}
