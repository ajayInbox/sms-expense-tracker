package com.finance.mvp.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final int MAX_USER_AGENT_LENGTH = 120;
    private static final Set<String> SENSITIVE_QUERY_KEYS = Set.of(
        "token", "accesstoken", "refreshtoken", "password", "secret", "apikey", "key"
    );

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        if (log.isDebugEnabled()) {
            log.debug(
                "HTTP -> {} {} clientIp={}",
                sanitize(request.getMethod()),
                formatTarget(request),
                resolveClientIp(request)
            );
        }

        Throwable thrown = null;
        try {
            filterChain.doFilter(request, response);
        } catch (Throwable ex) {
            thrown = ex;
            throw ex;
        } finally {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            int status = (thrown != null && response.getStatus() < 400)
                ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR
                : response.getStatus();

            Object userIdAttr = request.getAttribute(RequestIdFilter.USER_ID_ATTR);
            String userId = userIdAttr != null ? userIdAttr.toString() : "anonymous";
            Object roleAttr = request.getAttribute(RequestIdFilter.USER_ROLE_ATTR);
            String role = roleAttr != null ? roleAttr.toString() : "-";
            Object errorCodeAttr = request.getAttribute(RequestIdFilter.ERROR_CODE_ATTR);
            String errorPart = errorCodeAttr != null ? " errorCode=" + sanitize(errorCodeAttr.toString()) : "";
            long reqBytes = request.getContentLengthLong();
            String reqBytesPart = reqBytes >= 0 ? " reqBytes=" + reqBytes : "";
            String userAgent = sanitizeUserAgent(request.getHeader("User-Agent"));

            String message = "HTTP {} {} status={} durationMs={} userId={} role={}{}{} clientIp={} ua=\"{}\"";
            Object[] args = new Object[] {
                sanitize(request.getMethod()),
                formatTarget(request),
                status,
                durationMs,
                userId,
                role,
                errorPart,
                reqBytesPart,
                resolveClientIp(request),
                userAgent
            };

            if (status >= 500 || thrown != null) {
                log.error(message, args);
            } else if (status >= 400) {
                log.warn(message, args);
            } else {
                log.info(message, args);
            }
        }
    }

    private static String formatTarget(HttpServletRequest request) {
        String uri = sanitize(request.getRequestURI());
        String query = request.getQueryString();
        if (query == null || query.isBlank()) {
            return uri;
        }
        return uri + "?" + sanitizeQuery(query);
    }

    private static String sanitizeQuery(String rawQuery) {
        String cleaned = sanitize(rawQuery);
        String[] pairs = cleaned.split("&");
        StringBuilder sb = new StringBuilder(cleaned.length());
        for (int i = 0; i < pairs.length; i++) {
            if (i > 0) sb.append('&');
            String pair = pairs[i];
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String key = pair.substring(0, eq);
                String normalizedKey = key.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
                if (SENSITIVE_QUERY_KEYS.contains(normalizedKey)) {
                    sb.append(key).append("=***");
                } else {
                    sb.append(pair);
                }
            } else {
                sb.append(pair);
            }
        }
        return sb.toString();
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            String first = (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            if (!first.isEmpty()) {
                return sanitize(first);
            }
        }
        return sanitize(request.getRemoteAddr());
    }

    private static String sanitizeUserAgent(String ua) {
        if (ua == null || ua.isBlank()) {
            return "-";
        }
        String cleaned = sanitize(ua).replace('"', '\'');
        return cleaned.length() > MAX_USER_AGENT_LENGTH
            ? cleaned.substring(0, MAX_USER_AGENT_LENGTH)
            : cleaned;
    }

    private static String sanitize(String value) {
        if (value == null) return "";
        return value.replaceAll("[\\r\\n\\t]", " ").trim();
    }
}
