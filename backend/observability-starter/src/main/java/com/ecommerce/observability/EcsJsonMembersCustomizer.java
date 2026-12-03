package com.ecommerce.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;
import org.springframework.core.env.Environment;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Redacts sensitive field names and patterns from Spring Boot ECS structured log events
 * when observability.redaction-enabled=true (production/staging/test default).
 * In local development, redaction defaults to false unless explicitly enabled.
 */
public class EcsJsonMembersCustomizer implements StructuredLoggingJsonMembersCustomizer<ILoggingEvent> {

    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwd", "pwd", "secret", "clientsecret", "client_secret",
            "token", "accesstoken", "access_token", "refreshtoken", "refresh_token",
            "jwt", "authorization", "cookie", "set-cookie", "uploadurl", "upload_url",
            "presignedurl", "signature", "webhooksecret", "webhook_secret",
            "apikey", "api_key", "credential", "credentials", "cvv", "card", "cardnumber"
    );

    private static final Pattern BEARER_PATTERN =
            Pattern.compile("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern AWS_QUERY_SECRET_PATTERN =
            Pattern.compile("(?i)(X-Amz-Signature|X-Amz-Security-Token|X-Amz-Credential)=[^&\\s\"']+");
    private static final Pattern AWS_KEY_PATTERN =
            Pattern.compile("\\b(AKIA|ASIA)[0-9A-Z]{16}\\b");
    private static final Pattern KV_SECRET_PATTERN =
            Pattern.compile("(?i)\\b(password|passwd|secret|token|authorization|uploadUrl)\\s*[=:]\\s*[^,\\s\"'}]+");
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("\\b([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})\\b");

    private final boolean redactionEnabled;

    public EcsJsonMembersCustomizer(Environment environment) {
        this.redactionEnabled = environment != null
                && environment.getProperty("observability.redaction-enabled", Boolean.class, false);
    }

    @Override
    public void customize(JsonWriter.Members<ILoggingEvent> members) {
        if (!redactionEnabled) {
            return;
        }
        // JsonWriter pathFilters are exclusion predicates: true means omit the member from JSON output
        members.applyingPathFilter(EcsJsonMembersCustomizer::isSensitivePath);
        members.applyingValueProcessor(JsonWriter.ValueProcessor.of(String.class, EcsJsonMembersCustomizer::redactString));
    }

    static boolean isSensitivePath(JsonWriter.MemberPath path) {
        if (path == null) {
            return false;
        }
        String normalized = path.toUnescapedString().toLowerCase(Locale.ROOT);
        for (String sensitive : SENSITIVE_KEYS) {
            if (normalized.equals(sensitive)
                    || normalized.endsWith("." + sensitive)
                    || normalized.contains("_" + sensitive)
                    || normalized.contains(sensitive + "_")) {
                return true;
            }
        }
        return false;
    }

    static String redactString(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String sanitized = BEARER_PATTERN.matcher(value).replaceAll("$1 [REDACTED]");
        sanitized = AWS_QUERY_SECRET_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = AWS_KEY_PATTERN.matcher(sanitized).replaceAll("[REDACTED_AWS_KEY]");
        sanitized = KV_SECRET_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = EMAIL_PATTERN.matcher(sanitized).replaceAll("$1***$2");
        return sanitized;
    }
}
