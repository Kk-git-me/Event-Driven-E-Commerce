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

import java.io.IOException;

/**
 * Populates canonical MDC correlation, HTTP metadata, and W3C trace context for every request,
 * emitting lifecycle start/completion events using monotonic timing without logging request/response payloads.
 */
public class MdcCorrelationFilter extends OncePerRequestFilter implements Ordered {

    private static final Logger log = LoggerFactory.getLogger(MdcCorrelationFilter.class);
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    private final Tracer tracer;

    public MdcCorrelationFilter(Tracer tracer) {
        this.tracer = tracer;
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
        if (!noisyHealthPoll && log.isDebugEnabled()) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("http.request.started")) {
                log.debug("HTTP request started: {} {}", request.getMethod(), request.getRequestURI());
            }
        }

        Throwable uncaught = null;
        try {
            filterChain.doFilter(request, response);
        } catch (Throwable ex) {
            uncaught = ex;
            throw ex;
        } finally {
            // Re-sync in case downstream filters (e.g. gateway JWT filter) resolved user attributes or span state
            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ID, request.getHeader("X-User-Id"));
            ObservabilityMdc.putIfPresent(ObservabilityMdc.USER_ROLE, request.getHeader("X-User-Role"));
            ObservabilityMdc.syncTraceContext(tracer);

            int status = uncaught != null && response.getStatus() < 400 ? 500 : response.getStatus();
            MDC.put(ObservabilityMdc.HTTP_STATUS, String.valueOf(status));

            if (uncaught != null) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("http.request.failed", startNanos)) {
                    if (!ObservabilityMdc.isExceptionLogged(uncaught)) {
                        log.error("HTTP request failed: {} {} status={}", request.getMethod(), request.getRequestURI(), status, uncaught);
                        ObservabilityMdc.markExceptionLogged(uncaught);
                    } else {
                        log.debug("HTTP request completed after handled failure: {} {} status={}", request.getMethod(), request.getRequestURI(), status);
                    }
                }
            } else if (!noisyHealthPoll) {
                String action = status >= 500 ? "http.request.failed" : "http.request.completed";
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration(action, startNanos)) {
                    if (status >= 500) {
                        log.error("HTTP request completed with server error: {} {} status={} durationMs={}",
                                request.getMethod(), request.getRequestURI(), status, MDC.get(ObservabilityMdc.DURATION_MS));
                    } else {
                        log.info("HTTP request completed: {} {} status={} durationMs={}",
                                request.getMethod(), request.getRequestURI(), status, MDC.get(ObservabilityMdc.DURATION_MS));
                    }
                }
            }

            ObservabilityMdc.clearLoggedExceptions();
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

    private static boolean isActuatorProbe(String uri) {
        return uri != null && (uri.startsWith("/actuator/health") || uri.startsWith("/actuator/prometheus"));
    }
}
