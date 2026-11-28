package com.ecommerce.observability;

import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Populates canonical MDC correlation, HTTP metadata, and W3C trace context for every request,
 * emitting lifecycle start/completion events using monotonic timing.
 * Logs request/response headers and payloads only when enabled by environment configuration.
 */
public class MdcCorrelationFilter extends OncePerRequestFilter implements Ordered {

    private static final Logger log = LoggerFactory.getLogger(MdcCorrelationFilter.class);
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;
    private static final int MAX_BODY_BYTES = 8192;

    private final Tracer tracer;
    private final ObservabilityProperties properties;

    public MdcCorrelationFilter(Tracer tracer) {
        this(tracer, new ObservabilityProperties());
    }

    public MdcCorrelationFilter(Tracer tracer, ObservabilityProperties properties) {
        this.tracer = tracer;
        this.properties = properties != null ? properties : new ObservabilityProperties();
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        String incomingCorrelation = request.getHeader(ObservabilityMdc.HEADER_CORRELATION_ID);
        if (incomingCorrelation == null || incomingCorrelation.isBlank()) {
            incomingCorrelation = request.getHeader(ObservabilityMdc.HEADER_REQUEST_ID);
        }
        String correlationId = ObservabilityMdc.resolveOrGenerateCorrelationId(incomingCorrelation);

        ObservabilityMdc.putCorrelationId(correlationId);
        ObservabilityMdc.putIfPresent(ObservabilityMdc.HTTP_METHOD, request.getMethod());
        ObservabilityMdc.putIfPresent(ObservabilityMdc.HTTP_PATH, request.getRequestURI());
        ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ID, request.getHeader("X-User-Id"));
        ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ROLE, request.getHeader("X-User-Role"));
        ObservabilityMdc.applyTraceparentIfMissing(request.getHeader(ObservabilityMdc.HEADER_TRACEPARENT));
        ObservabilityMdc.syncTraceContext(tracer);

        response.setHeader(ObservabilityMdc.HEADER_CORRELATION_ID, correlationId);

        boolean noisyHealthPoll = isActuatorProbe(request.getRequestURI());
        boolean sseOrBinary = isSseOrBinary(request);
        boolean wrapBodies = !noisyHealthPoll && !sseOrBinary && properties.isLogPayloads();

        ContentCachingRequestWrapper wrappedRequest = wrapBodies
                ? new ContentCachingRequestWrapper(request, MAX_BODY_BYTES) : null;
        ContentCachingResponseWrapper wrappedResponse = wrapBodies
                ? new ContentCachingResponseWrapper(response) : null;

        HttpServletRequest effectiveRequest = wrappedRequest != null ? wrappedRequest : request;
        HttpServletResponse effectiveResponse = wrappedResponse != null ? wrappedResponse : response;

        if (!noisyHealthPoll && log.isDebugEnabled()) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("http.request.started")) {
                if (properties.isLogHeaders()) {
                    log.debug("HTTP request started: {} {} query={} headers={}",
                            request.getMethod(), request.getRequestURI(),
                            nullToEmpty(request.getQueryString()), collectHeaders(request));
                } else {
                    log.debug("HTTP request started: {} {}", request.getMethod(), request.getRequestURI());
                }
            }
        }

        try {
            ObservabilityMdc.callWithExceptionScope(() -> {
                executeFilteredRequest(request, effectiveRequest, effectiveResponse, wrappedRequest,
                        wrappedResponse, filterChain, wrapBodies, noisyHealthPoll, startNanos);
                return null;
            });
        } catch (ServletException | IOException | RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new ServletException(ex);
        }
    }

    private void executeFilteredRequest(HttpServletRequest request,
                                        HttpServletRequest effectiveRequest,
                                        HttpServletResponse effectiveResponse,
                                        ContentCachingRequestWrapper wrappedRequest,
                                        ContentCachingResponseWrapper wrappedResponse,
                                        FilterChain filterChain,
                                        boolean wrapBodies,
                                        boolean noisyHealthPoll,
                                        long startNanos) throws ServletException, IOException {
        Throwable uncaught = null;
        try {
            filterChain.doFilter(effectiveRequest, effectiveResponse);
        } catch (Throwable ex) {
            uncaught = ex;
            throw ex;
        } finally {
            // Re-sync in case downstream filters (e.g. gateway JWT filter) resolved user attributes or span state
            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ID, effectiveRequest.getHeader("X-User-Id"));
            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ROLE, effectiveRequest.getHeader("X-User-Role"));
            ObservabilityMdc.syncTraceContext(tracer);

            int status = uncaught != null && effectiveResponse.getStatus() < 400 ? 500 : effectiveResponse.getStatus();
            MDC.put(ObservabilityMdc.HTTP_STATUS, String.valueOf(status));

            String reqBody = wrappedRequest != null ? extractBody(wrappedRequest.getContentAsByteArray()) : null;
            String resBody = wrappedResponse != null ? extractBody(wrappedResponse.getContentAsByteArray()) : null;

            if (wrappedResponse != null) {
                wrappedResponse.copyBodyToResponse();
            }

            if (uncaught != null) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("http.request.failed", startNanos)) {
                    if (!ObservabilityMdc.isExceptionLogged(uncaught)) {
                        if (wrapBodies) {
                            log.error("HTTP request failed: {} {} status={} requestBody={} responseBody={}",
                                    request.getMethod(), request.getRequestURI(), status, reqBody, resBody, uncaught);
                        } else {
                            log.error("HTTP request failed: {} {} status={}",
                                    request.getMethod(), request.getRequestURI(), status, uncaught);
                        }
                        ObservabilityMdc.markExceptionLogged(uncaught);
                    } else {
                        log.debug("HTTP request completed after handled failure: {} {} status={}",
                                request.getMethod(), request.getRequestURI(), status);
                    }
                }
            } else if (!noisyHealthPoll) {
                String action = status >= 500 ? "http.request.failed" : "http.request.completed";
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration(action, startNanos)) {
                    if (status >= 500) {
                        if (wrapBodies) {
                            log.error("HTTP request completed with server error: {} {} status={} durationMs={} requestBody={} responseBody={}",
                                    request.getMethod(), request.getRequestURI(), status,
                                    MDC.get(ObservabilityMdc.DURATION_MS), reqBody, resBody);
                        } else {
                            log.error("HTTP request completed with server error: {} {} status={} durationMs={}",
                                    request.getMethod(), request.getRequestURI(), status, MDC.get(ObservabilityMdc.DURATION_MS));
                        }
                    } else if (wrapBodies) {
                        log.info("HTTP request completed: {} {} status={} durationMs={} requestBody={} responseBody={}",
                                request.getMethod(), request.getRequestURI(), status,
                                MDC.get(ObservabilityMdc.DURATION_MS), reqBody, resBody);
                    } else {
                        log.info("HTTP request completed: {} {} status={} durationMs={}",
                                request.getMethod(), request.getRequestURI(), status, MDC.get(ObservabilityMdc.DURATION_MS));
                    }
                }
            }

            MDC.remove(ObservabilityMdc.CORRELATION_ID);
            MDC.remove(ObservabilityMdc.TRANSACTION_ID);
            MDC.remove(ObservabilityMdc.TRACE_ID);
            MDC.remove(ObservabilityMdc.SPAN_ID);
            MDC.remove(ObservabilityMdc.HTTP_METHOD);
            MDC.remove(ObservabilityMdc.HTTP_PATH);
            MDC.remove(ObservabilityMdc.HTTP_STATUS);
            MDC.remove(ObservabilityMdc.USER_ID);
            MDC.remove(ObservabilityMdc.USER_ROLE);
            MDC.remove(ObservabilityMdc.ORDER_ID);
            MDC.remove(ObservabilityMdc.PRODUCT_ID);
            MDC.remove(ObservabilityMdc.PAYMENT_ID);
            MDC.remove(ObservabilityMdc.EVENT_ID);
            MDC.remove(ObservabilityMdc.EVENT_TYPE);
        }
    }

    private Map<String, String> collectHeaders(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            String value = request.getHeader(name);
            if (properties.isRedactionEnabled() && isSensitiveHeader(name)) {
                headers.put(name, "[REDACTED]");
            } else {
                headers.put(name, value);
            }
        }
        return headers;
    }

    private String extractBody(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        String body = new String(bytes, StandardCharsets.UTF_8);
        if (properties.isRedactionEnabled()) {
            body = EcsJsonMembersCustomizer.redactString(body);
        }
        return body.length() > MAX_BODY_BYTES ? body.substring(0, MAX_BODY_BYTES) + "...[truncated]" : body;
    }

    private static boolean isSensitiveHeader(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase();
        return lower.contains("authorization") || lower.contains("cookie")
                || lower.contains("secret") || lower.contains("token")
                || lower.contains("signature") || lower.contains("api-key");
    }

    private static boolean isSseOrBinary(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String accept = request.getHeader("Accept");
        String contentType = request.getContentType();
        return (uri != null && uri.endsWith("/events"))
                || (accept != null && accept.contains("text/event-stream"))
                || (contentType != null && contentType.toLowerCase().startsWith("multipart/"));
    }

    private static String nullToEmpty(String value) {
        return value != null ? value : "";
    }

    private static boolean isActuatorProbe(String uri) {
        return uri != null && (uri.startsWith("/actuator/health") || uri.startsWith("/actuator/prometheus"));
    }
}
