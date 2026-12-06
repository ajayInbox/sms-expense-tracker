package com.finance.mvp.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_ATTR = "requestId";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String USER_ID_ATTR = "authUserId";
    public static final String USER_ROLE_ATTR = "authUserRole";
    public static final String USER_ID_MDC_KEY = "userId";
    public static final String ERROR_CODE_ATTR = "apiErrorCode";
    private static final int MAX_REQUEST_ID_LENGTH = 64;

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String requestId = sanitizeRequestId(request.getHeader(REQUEST_ID_HEADER));

        request.setAttribute(REQUEST_ID_ATTR, requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId);
        MDC.put(REQUEST_ID_ATTR, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(USER_ID_MDC_KEY);
            MDC.remove(REQUEST_ID_ATTR);
        }
    }

    private static String sanitizeRequestId(String incoming) {
        if (incoming == null) {
            return generateRequestId();
        }
        String cleaned = incoming.replaceAll("[\\r\\n\\t]", "").trim();
        if (cleaned.isEmpty()) {
            return generateRequestId();
        }
        return cleaned.length() > MAX_REQUEST_ID_LENGTH
            ? cleaned.substring(0, MAX_REQUEST_ID_LENGTH)
            : cleaned;
    }

    private static String generateRequestId() {
        return "req_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    public static String currentRequestId(HttpServletRequest request) {
        if (request != null) {
            Object attr = request.getAttribute(REQUEST_ID_ATTR);
            if (attr instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        String mdc = MDC.get(REQUEST_ID_ATTR);
        return (mdc != null && !mdc.isBlank()) ? mdc : "req_unknown";
    }
}
