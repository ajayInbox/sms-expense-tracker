package com.finance.mvp;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.finance.mvp.auth.AuthDtos.AuthResponse;
import com.finance.mvp.auth.AuthDtos.RegisterRequest;
import com.finance.mvp.common.ApiError;
import com.finance.mvp.common.RequestIdFilter;
import com.finance.mvp.common.RequestLoggingFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RequestObservabilityIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger requestLogger;

    @BeforeEach
    void attachLogAppender() {
        requestLogger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        requestLogger.addAppender(logAppender);
    }

    @AfterEach
    void detachLogAppender() {
        if (requestLogger != null && logAppender != null) {
            requestLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    void logsEveryRequestWithCorrelationIdUserContextDurationAndErrorCodes() {
        // 1. Anonymous health check with custom X-Request-Id and sensitive query parameter
        HttpHeaders healthHeaders = new HttpHeaders();
        healthHeaders.set(RequestIdFilter.REQUEST_ID_HEADER, "req-custom-123");
        healthHeaders.set("User-Agent", "ObsTest/1.0");
        ResponseEntity<String> healthResp = restTemplate.exchange(
            "/api/v1/health?token=secret-value&check=1",
            HttpMethod.GET,
            new HttpEntity<>(healthHeaders),
            String.class
        );
        assertThat(healthResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResp.getHeaders().getFirst(RequestIdFilter.REQUEST_ID_HEADER)).isEqualTo("req-custom-123");

        ILoggingEvent healthEvent = lastEvent();
        assertThat(healthEvent.getLevel()).isEqualTo(Level.INFO);
        assertThat(healthEvent.getMDCPropertyMap().get("requestId")).isEqualTo("req-custom-123");
        assertThat(healthEvent.getFormattedMessage())
            .contains("HTTP GET /api/v1/health?token=***&check=1")
            .contains("status=200")
            .contains("durationMs=")
            .contains("userId=anonymous")
            .contains("role=-")
            .contains("ua=\"ObsTest/1.0\"");

        // 2. Unauthenticated protected endpoint -> WARN with errorCode=UNAUTHORIZED
        ResponseEntity<ApiError> unauthResp = restTemplate.getForEntity("/api/v1/categories", ApiError.class);
        assertThat(unauthResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unauthResp.getHeaders().getFirst(RequestIdFilter.REQUEST_ID_HEADER)).startsWith("req_");

        ILoggingEvent unauthEvent = lastEvent();
        assertThat(unauthEvent.getLevel()).isEqualTo(Level.WARN);
        assertThat(unauthEvent.getFormattedMessage())
            .contains("HTTP GET /api/v1/categories")
            .contains("status=401")
            .contains("errorCode=UNAUTHORIZED")
            .contains("userId=anonymous");

        // 3. Register and call authenticated endpoint -> logs authenticated userId & role
        String email = "obs-" + UUID.randomUUID() + "@example.com";
        ResponseEntity<AuthResponse> regResp = restTemplate.postForEntity(
            "/api/v1/auth/register",
            new RegisterRequest(email, "Password123!", "Observer User"),
            AuthResponse.class
        );
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID userId = regResp.getBody().user().id();

        HttpHeaders authHeaders = new HttpHeaders();
        authHeaders.setBearerAuth(regResp.getBody().accessToken());
        ResponseEntity<ApiError> sysCatDelete = restTemplate.exchange(
            "/api/v1/categories/cat_food",
            HttpMethod.DELETE,
            new HttpEntity<>(authHeaders),
            ApiError.class
        );
        assertThat(sysCatDelete.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ILoggingEvent authEvent = lastEvent();
        assertThat(authEvent.getLevel()).isEqualTo(Level.WARN);
        assertThat(authEvent.getMDCPropertyMap().get("userId")).isEqualTo(userId.toString());
        assertThat(authEvent.getFormattedMessage())
            .contains("HTTP DELETE /api/v1/categories/cat_food")
            .contains("status=403")
            .contains("userId=" + userId)
            .contains("role=USER")
            .contains("errorCode=SYSTEM_CATEGORY_IMMUTABLE");
    }

    private ILoggingEvent lastEvent() {
        assertThat(logAppender.list).isNotEmpty();
        return logAppender.list.get(logAppender.list.size() - 1);
    }
}
