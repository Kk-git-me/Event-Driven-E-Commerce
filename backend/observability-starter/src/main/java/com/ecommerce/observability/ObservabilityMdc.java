package com.ecommerce.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Canonical ECS-compatible MDC keys, monotonic elapsed time helpers, redaction utilities,
 * and boundary-once exception tracking across HTTP, Kafka, service, and persistence layers.
 */
public final class ObservabilityMdc {

    public static final String TRACE_ID = "trace.id";
    public static final String SPAN_ID = "span.id";
    public static final String TRANSACTION_ID = "transaction.id";
    public static final String CORRELATION_ID = "correlation.id";
    public static final String EVENT_ACTION = "event.action";
    public static final String DURATION_MS = "duration_ms";

    public static final String HTTP_METHOD = "http.request.method";
    public static final String HTTP_PATH = "url.path";
    public static final String HTTP_STATUS = "http.response.status_code";

    public static final String USER_ID = "user.id";
    public static final String USER_ROLE = "user.role";
    public static final String ORDER_ID = "order.id";
    public static final String PRODUCT_ID = "product.id";
    public static final String PAYMENT_ID = "payment.id";
    public static final String EVENT_ID = "event.id";
    public static final String EVENT_TYPE = "event.type";

    public static final String KAFKA_TOPIC = "messaging.kafka.topic";
    public static final String KAFKA_PARTITION = "messaging.kafka.partition";
    public static final String KAFKA_OFFSET = "messaging.kafka.offset";

    public static final String DB_SYSTEM = "db.system";
    public static final String DB_OPERATION = "db.operation";
    public static final String DB_BATCH_SIZE = "db.batch.size";

    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    public static final String HEADER_REQUEST_ID = "X-Request-Id";
    public static final String HEADER_TRACEPARENT = "traceparent";

    private static final Pattern SAFE_CORRELATION_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{6,64}$");
    private static final Pattern SAFE_TRACEPARENT_PATTERN =
            Pattern.compile("^[0-9a-f]{2}-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}$");

    private static final int MAX_SUMMARY_LENGTH = 2000;

    private static volatile boolean redactionEnabled = false;
    private static volatile boolean logPayloads = true;
    private static volatile boolean logHeaders = true;

    private static final ScopedValue<Set<Throwable>> LOGGED_EXCEPTIONS = ScopedValue.newInstance();

    private ObservabilityMdc() {
    }

    public static void configureRuntimeFlags(boolean redaction, boolean payloads, boolean headers) {
        redactionEnabled = redaction;
        logPayloads = payloads;
        logHeaders = headers;
    }

    public static boolean isRedactionEnabled() {
        return redactionEnabled;
    }

    public static boolean isLogPayloads() {
        return logPayloads;
    }

    public static boolean isLogHeaders() {
        return logHeaders;
    }

    public static Scope withAction(String action) {
        return withFields(Map.of(EVENT_ACTION, action));
    }

    public static Scope withActionAndDuration(String action, long startNanos) {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put(EVENT_ACTION, action);
        entries.put(DURATION_MS, formatElapsedMs(startNanos));
        return withFields(entries);
    }

    public static Scope withFields(Map<String, String> entries) {
        Map<String, String> previous = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String key = entry.getKey();
            previous.put(key, MDC.get(key));
            if (entry.getValue() != null && !entry.getValue().isBlank()) {
                MDC.put(key, entry.getValue());
            }
        }
        return () -> {
            for (Map.Entry<String, String> entry : previous.entrySet()) {
                if (entry.getValue() == null) {
                    MDC.remove(entry.getKey());
                } else {
                    MDC.put(entry.getKey(), entry.getValue());
                }
            }
        };
    }

    public static void putIfPresent(String key, Object value) {
        if (key != null && value != null) {
            String text = value.toString().trim();
            if (!text.isEmpty()) {
                MDC.put(key, text);
            }
        }
    }

    public static String resolveOrGenerateCorrelationId(String candidate) {
        if (candidate != null && SAFE_CORRELATION_PATTERN.matcher(candidate.trim()).matches()) {
            return candidate.trim();
        }
        return UUID.randomUUID().toString();
    }

    public static void putCorrelationId(String correlationId) {
        String safe = resolveOrGenerateCorrelationId(correlationId);
        MDC.put(CORRELATION_ID, safe);
        MDC.put(TRANSACTION_ID, safe);
    }

    public static void applyTraceparentIfMissing(String traceparent) {
        if (traceparent == null || traceparent.isBlank()) {
            return;
        }
        var matcher = SAFE_TRACEPARENT_PATTERN.matcher(traceparent.trim().toLowerCase(Locale.ROOT));
        if (matcher.matches()) {
            if (MDC.get(TRACE_ID) == null) {
                MDC.put(TRACE_ID, matcher.group(1));
            }
            if (MDC.get(SPAN_ID) == null) {
                MDC.put(SPAN_ID, matcher.group(2));
            }
        }
    }

    public static void syncTraceContext(Tracer tracer) {
        if (tracer == null) {
            return;
        }
        Span current = tracer.currentSpan();
        if (current != null && current.context() != null) {
            putIfPresent(TRACE_ID, current.context().traceId());
            putIfPresent(SPAN_ID, current.context().spanId());
        }
    }

    public static String formatElapsedMs(long startNanos) {
        double elapsed = Math.max(0L, System.nanoTime() - startNanos) / 1_000_000.0;
        return String.format(Locale.ROOT, "%.2f", elapsed);
    }

    public static double elapsedMs(long startNanos) {
        return Math.max(0L, System.nanoTime() - startNanos) / 1_000_000.0;
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return redactionEnabled ? "[redacted]" : "";
        }
        if (!redactionEnabled) {
            return email;
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 1) {
            return "***" + (atIndex >= 0 ? email.substring(atIndex) : "");
        }
        return email.substring(0, Math.min(2, atIndex)) + "***" + email.substring(atIndex);
    }

    public static String summarizeArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(summarizeValue(args[i]));
            if (sb.length() >= MAX_SUMMARY_LENGTH) {
                return sb.substring(0, MAX_SUMMARY_LENGTH) + "...]";
            }
        }
        return sb.append("]").toString();
    }

    public static String summarizeValue(Object value) {
        if (value == null) {
            return "null";
        }
        String className = value.getClass().getName();
        if (className.startsWith("jakarta.servlet.")
                || className.startsWith("org.springframework.web.servlet.")
                || className.startsWith("java.io.InputStream")
                || value instanceof byte[]) {
            if (value instanceof byte[] bytes) {
                return "<byte[" + bytes.length + "]>";
            }
            return "<" + value.getClass().getSimpleName() + ">";
        }
        String text;
        if (value.getClass().isArray()) {
            int len = Array.getLength(value);
            Object[] items = new Object[Math.min(len, 20)];
            for (int i = 0; i < items.length; i++) {
                items[i] = Array.get(value, i);
            }
            text = Arrays.toString(items);
        } else {
            try {
                text = String.valueOf(value);
            } catch (Exception e) {
                text = "<" + value.getClass().getSimpleName() + ">";
            }
        }
        if (redactionEnabled) {
            text = EcsJsonMembersCustomizer.redactString(text);
        }
        if (text.length() > MAX_SUMMARY_LENGTH) {
            return text.substring(0, MAX_SUMMARY_LENGTH) + "...";
        }
        return text;
    }

    public static boolean hasExceptionScope() {
        return LOGGED_EXCEPTIONS.isBound();
    }

    public static <R, X extends Throwable> R callWithExceptionScope(ScopedValue.CallableOp<? extends R, X> op) throws X {
        if (LOGGED_EXCEPTIONS.isBound()) {
            return op.call();
        }
        Set<Throwable> scopedSet = Collections.newSetFromMap(new IdentityHashMap<>());
        return ScopedValue.where(LOGGED_EXCEPTIONS, scopedSet).call(op);
    }

    public static boolean isExceptionLogged(Throwable throwable) {
        if (throwable == null || !LOGGED_EXCEPTIONS.isBound()) {
            return false;
        }
        Set<Throwable> set = LOGGED_EXCEPTIONS.get();
        Throwable current = throwable;
        int guard = 0;
        while (current != null && guard++ < 16) {
            if (set.contains(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    public static void markExceptionLogged(Throwable throwable) {
        if (throwable == null || !LOGGED_EXCEPTIONS.isBound()) {
            return;
        }
        Set<Throwable> set = LOGGED_EXCEPTIONS.get();
        Throwable current = throwable;
        int guard = 0;
        while (current != null && guard++ < 16) {
            set.add(current);
            current = current.getCause();
        }
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
