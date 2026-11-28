package com.ecommerce.observability;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Provides safe platform defaults for ECS structured logging, W3C tracing,
 * and rolling NDJSON file output unless explicitly overridden per service or environment.
 */
public class ObservabilityDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String PROPERTY_SOURCE_NAME = "ecommerceObservabilityDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String appName = environment.getProperty("spring.application.name", "application");
        String envName = environment.getActiveProfiles().length > 0
                ? String.join(",", environment.getActiveProfiles())
                : "local";

        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("logging.structured.ecs.service.name", "${spring.application.name:" + appName + "}");
        defaults.put("logging.structured.ecs.service.version", "${observability.service-version:0.0.1-SNAPSHOT}");
        defaults.put("logging.structured.ecs.service.environment", "${observability.environment:" + envName + "}");
        defaults.put("logging.structured.format.console", "ecs");
        defaults.put("logging.structured.format.file", "ecs");
        defaults.put("logging.file.name", "${LOG_DIR:logs}/${spring.application.name:" + appName + "}.log");
        defaults.put("logging.level.com.ecommerce", "DEBUG");
        defaults.put("logging.level.org.hibernate.orm.jdbc.bind", "OFF");
        defaults.put("management.tracing.sampling.probability", "1.0");
        defaults.put("management.tracing.propagation.type", "w3c");
        defaults.put("management.tracing.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.metrics.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.tracing.export.enabled", "${OTLP_EXPORT_ENABLED:false}");
        defaults.put("management.otlp.logging.export.enabled", "${OTLP_EXPORT_ENABLED:false}");

        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
