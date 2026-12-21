package com.finance.mvp.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, ex.getCode());
        if (ex.getStatus().is5xxServerError()) {
            log.error("ApiException on {} {}: status={} code={} message={}",
                request.getMethod(), request.getRequestURI(), ex.getStatus().value(), ex.getCode(), ex.getMessage(), ex);
        } else {
            log.warn("ApiException on {} {}: status={} code={} message={}",
                request.getMethod(), request.getRequestURI(), ex.getStatus().value(), ex.getCode(), ex.getMessage());
        }
        return ResponseEntity.status(ex.getStatus())
            .body(new ApiError(
                ex.getCode(),
                ex.getMessage(),
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "VALIDATION_ERROR");
        String message = ex.getBindingResult().getFieldErrors().stream()
            .map(this::formatFieldError)
            .collect(Collectors.joining("; "));
        if (message.isBlank()) {
            message = "Request validation failed";
        }
        log.warn("Validation failed on {} {}: {}", request.getMethod(), request.getRequestURI(), message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ApiError(
                "VALIDATION_ERROR",
                message,
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "MALFORMED_JSON");
        log.warn("Malformed JSON on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ApiError(
                "MALFORMED_JSON",
                "Malformed JSON request body",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuth(AuthenticationException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "UNAUTHORIZED");
        log.warn("Authentication failed on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(new ApiError(
                "UNAUTHORIZED",
                "Authentication is required",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "FORBIDDEN");
        log.warn("Access denied on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(new ApiError(
                "FORBIDDEN",
                "Insufficient permissions for this resource",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "CONFLICT");
        log.warn("Data integrity conflict on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(new ApiError(
                "CONFLICT",
                "Resource conflicts with an existing record",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "INVALID_PARAMETER");
        String message = "Invalid value for parameter '" + ex.getName() + "'";
        log.warn("Parameter type mismatch on {} {}: {}", request.getMethod(), request.getRequestURI(), message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ApiError(
                "INVALID_PARAMETER",
                message,
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParam(MissingServletRequestParameterException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "MISSING_PARAMETER");
        String message = "Missing required parameter '" + ex.getParameterName() + "'";
        log.warn("Missing parameter on {} {}: {}", request.getMethod(), request.getRequestURI(), message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new ApiError(
                "MISSING_PARAMETER",
                message,
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "METHOD_NOT_ALLOWED");
        log.warn("Method not allowed on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .body(new ApiError(
                "METHOD_NOT_ALLOWED",
                "HTTP method " + ex.getMethod() + " is not supported for this endpoint",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(NoResourceFoundException ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "NOT_FOUND");
        log.warn("Resource not found on {} {}", request.getMethod(), request.getRequestURI());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(new ApiError(
                "NOT_FOUND",
                "Resource not found",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        request.setAttribute(RequestIdFilter.ERROR_CODE_ATTR, "INTERNAL_ERROR");
        log.error("Unhandled exception on {} {}: {}", request.getMethod(), request.getRequestURI(), ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(new ApiError(
                "INTERNAL_ERROR",
                "Unexpected server error",
                RequestIdFilter.currentRequestId(request),
                Instant.now()
            ));
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + ": " + (error.getDefaultMessage() != null ? error.getDefaultMessage() : "invalid");
    }
}
