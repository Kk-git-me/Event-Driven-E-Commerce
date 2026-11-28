package com.ecommerce.identity.web;

import com.ecommerce.identity.service.AuthService;
import com.ecommerce.identity.web.dto.ErrorResponse;
import com.ecommerce.observability.ObservabilityMdc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(error.getField(), error.getDefaultMessage());
        }
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("http.validation.failed")) {
            log.warn("Validation failed with {} field error(s): fields={}", fieldErrors.size(), fieldErrors.keySet());
        }
        ObservabilityMdc.markExceptionLogged(ex);
        ErrorResponse errorResponse = new ErrorResponse(
                "VALIDATION_FAILED",
                "Input validation failed",
                fieldErrors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgumentException(IllegalArgumentException ex) {
        log.warn("Bad request rejected: {}", ex.getMessage());
        ObservabilityMdc.markExceptionLogged(ex);
        ErrorResponse errorResponse = new ErrorResponse("BAD_REQUEST", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleBadCredentialsException(BadCredentialsException ex) {
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.login.failed")) {
            log.warn("Authentication failed: invalid credentials");
        }
        ObservabilityMdc.markExceptionLogged(ex);
        ErrorResponse errorResponse = new ErrorResponse("UNAUTHORIZED", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleIllegalStateException(IllegalStateException ex) {
        log.warn("Request conflict: {}", ex.getMessage());
        ObservabilityMdc.markExceptionLogged(ex);
        ErrorResponse errorResponse = new ErrorResponse("CONFLICT", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(errorResponse);
    }

    @ExceptionHandler(AuthService.GoogleOnboardingRequiredException.class)
    public ResponseEntity<Map<String, Object>> handleGoogleOnboardingRequired(AuthService.GoogleOnboardingRequiredException ex) {
        log.info("Google OAuth onboarding required before issuing tokens");
        ObservabilityMdc.markExceptionLogged(ex);
        Map<String, Object> body = new HashMap<>();
        body.put("errorCode", "GOOGLE_ONBOARDING_REQUIRED");
        body.put("message", ex.getMessage());
        body.put("providerUserId", ex.getProviderUserId());
        body.put("email", ex.getEmail());
        body.put("name", ex.getName());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGenericException(Exception ex) {
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("http.request.failed")) {
            log.error("Unhandled exception in identity-service", ex);
        }
        ObservabilityMdc.markExceptionLogged(ex);
        ErrorResponse errorResponse = new ErrorResponse(
                "INTERNAL_SERVER_ERROR",
                "An unexpected error occurred"
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
    }
}
