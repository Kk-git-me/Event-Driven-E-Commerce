package com.ecommerce.gateway.filter;

import com.ecommerce.observability.ObservabilityMdc;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    private final SecretKey signingKey;

    public JwtAuthFilter(@Value("${jwt.secret:dGhpc2lzYXZlcnlzZWNyZXRrZXlmb3Jqd3RzaWduaW5nMTIzNDU2Nzg5MDEyMzQ1Njc4OTA=}") String secret) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();

        // 1. Block external access to internal endpoints
        if (path.startsWith("/internal/") || path.contains("/internal")) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.access.denied")) {
                log.warn("Blocked external request to internal path={}", path);
            }
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"errorCode\":\"FORBIDDEN\",\"message\":\"Access denied to internal endpoint\"}");
            return;
        }

        // 2. Public endpoints pass through without token
        if (isPublicPath(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        // 3. Protected endpoints require valid Bearer token
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.token.rejected")) {
                log.warn("Rejected unauthenticated request to path={}", path);
            }
            sendUnauthorizedResponse(response, "Missing or invalid Authorization header");
            return;
        }

        String token = authHeader.substring(7);
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            String userId = claims.getSubject();
            String userType = claims.get("userType", String.class);
            String username = claims.get("username", String.class);

            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ID, userId);
            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ROLE, userType != null ? "ROLE_" + userType : null);

            // Coarse role check for seller paths
            if (path.startsWith("/api/seller/") && !"SELLER".equalsIgnoreCase(userType)) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.access.denied")) {
                    log.warn("Forbidden seller endpoint access for userId={} path={}", userId, path);
                }
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json");
                response.getWriter().write("{\"errorCode\":\"FORBIDDEN\",\"message\":\"SELLER role required\"}");
                return;
            }

            // Propagate authenticated headers downstream to internal services
            HeaderMapRequestWrapper requestWrapper = new HeaderMapRequestWrapper(request);
            if (userId != null) {
                requestWrapper.addHeader("X-User-Id", userId);
            }
            if (userType != null) {
                requestWrapper.addHeader("X-User-Role", "ROLE_" + userType);
            }
            if (username != null) {
                requestWrapper.addHeader("X-User-Name", username);
            }

            filterChain.doFilter(requestWrapper, response);
        } catch (JwtException e) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("auth.token.rejected")) {
                log.warn("Rejected invalid or expired JWT for path={} reason={}", path, e.getClass().getSimpleName());
            }
            sendUnauthorizedResponse(response, "Invalid or expired token");
        }
    }

    private boolean isPublicPath(String path) {
        return path.startsWith("/api/auth/")
                || path.startsWith("/actuator/")
                || path.equals("/error")
                || (path.startsWith("/api/products") && !path.startsWith("/api/seller/"));
    }

    private void sendUnauthorizedResponse(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write(String.format("{\"errorCode\":\"UNAUTHORIZED\",\"message\":\"%s\"}", message));
    }

    public static class HeaderMapRequestWrapper extends HttpServletRequestWrapper {
        private final Map<String, String> customHeaders = new HashMap<>();

        public HeaderMapRequestWrapper(HttpServletRequest request) {
            super(request);
        }

        public void addHeader(String name, String value) {
            customHeaders.put(name, value);
        }

        @Override
        public String getHeader(String name) {
            String headerValue = customHeaders.get(name);
            return (headerValue != null) ? headerValue : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> set = new HashSet<>(customHeaders.keySet());
            Enumeration<String> e = ((HttpServletRequest) getRequest()).getHeaderNames();
            while (e.hasMoreElements()) {
                set.add(e.nextElement());
            }
            return Collections.enumeration(set);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if (customHeaders.containsKey(name)) {
                return Collections.enumeration(Collections.singletonList(customHeaders.get(name)));
            }
            return super.getHeaders(name);
        }
    }
}
