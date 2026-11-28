package com.ecommerce.observability;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Provides environment-aware defaults for ECS structured logging, W3C tracing,
 * rolling NDJSON files, and redaction visibility:
 * - In local/dev environments: shows full diagnostics by default (redaction disabled, payloads/headers/args/SQL binds visible).
 * - In production/staging/test environments: enforces strict redaction and disables bind/payload/argument logging by default.
 * All switches remain configurable per environment via properties or environment variables.
 */
public class ObservabilityDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String PROPERTY_SOURCE_NAME = "ecommerceObservabilityDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String appName = environment.getProperty("spring.application.name", "application");
        String profileEnv = environment.getActiveProfiles().length > 0
                ? String.join(",", environment.getActiveProfiles())
                : "local";
        String envName = environment.getProperty("observability.environment",
                environment.getProperty("APP_ENV", profileEnv));
        boolean localEnv = isLocalEnvironment(envName);

        String defaultRedaction = String.valueOf(!localEnv);
        String defaultVerbose = String.valueOf(localEnv);
        String defaultSqlBind = localEnv ? "TRACE" : "OFF";

        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("logging.structured.ecs.service.name", "${spring.application.name:" + appName + "}");
        defaults.put("logging.structured.ecs.service.version", "${observability.service-version:0.0.1-SNAPSHOT}");
        defaults.put("logging.structured.ecs.service.environment", "${observability.environment:" + envName + "}");
        defaults.put("logging.structured.format.console", "ecs");
        defaults.put("logging.structured.format.file", "ecs");
        defaults.put("logging.file.name", "${LOG_DIR:logs}/${spring.application.name:" + appName + "}.log");
        defaults.put("logging.level.com.ecommerce", "DEBUG");
        defaults.put("logging.level.org.hibernate.orm.jdbc.bind", "${SQL_BIND_LOG_LEVEL:" + defaultSqlBind + "}");
        defaults.put("observability.redaction-enabled", "${REDACTION_ENABLED:" + defaultRedaction + "}");
        defaults.put("observability.log-function-arguments", "${LOG_FUNCTION_ARGUMENTS:" + defaultVerbose + "}");
        defaults.put("observability.log-payloads", "${LOG_PAYLOADS:" + defaultVerbose + "}");
        defaults.put("observability.log-headers", "${LOG_HEADERS:" + defaultVerbose + "}");
        defaults.put("observability.log-sql-with-bindings", "${LOG_SQL_WITH_BINDINGS:" + defaultVerbose + "}");
        defaults.put("management.tracing.sampling.probability", "1.0");
        defaults.put("management.tracing.propagation.type", "w3c");
        defaults.put("management.tracing.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.metrics.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.tracing.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.logging.export.enabled", "${OTLP_EXPORT_ENABLED:false}");

        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults));

        boolean effectiveRedaction = environment.getProperty("observability.redaction-enabled", Boolean.class, !localEnv);
        boolean effectivePayloads = environment.getProperty("observability.log-payloads", Boolean.class, localEnv);
        boolean effectiveHeaders = environment.getProperty("observability.log-headers", Boolean.class, localEnv);
        ObservabilityMdc.configureRuntimeFlags(effectiveRedaction, effectivePayloads, effectiveHeaders);
    }

    static boolean isLocalEnvironment(String envName) {
        if (envName == null || envName.isBlank()) {
            return true;
        }
        String lower = envName.trim().toLowerCase(Locale.ROOT);
        return lower.equals("local")
                || lower.equals("dev")
                || lower.equals("development")
                || lower.equals("default");
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
