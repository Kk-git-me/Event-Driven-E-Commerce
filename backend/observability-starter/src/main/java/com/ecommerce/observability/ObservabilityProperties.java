package com.ecommerce.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration switches for shared platform logging, method tracing, and SQL instrumentation.
 */
@ConfigurationProperties(prefix = "observability")
public class ObservabilityProperties {

    private boolean enabled = true;
    private boolean functionLoggingEnabled = true;
    private boolean sqlDurationLoggingEnabled = true;
    private long slowSqlThresholdMs = 200L;
    private String serviceVersion = "0.0.1-SNAPSHOT";
    private String environment = "local";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isFunctionLoggingEnabled() {
        return functionLoggingEnabled;
    }

    public void setFunctionLoggingEnabled(boolean functionLoggingEnabled) {
        this.functionLoggingEnabled = functionLoggingEnabled;
    }

    public boolean isSqlDurationLoggingEnabled() {
        return sqlDurationLoggingEnabled;
    }

    public void setSqlDurationLoggingEnabled(boolean sqlDurationLoggingEnabled) {
        this.sqlDurationLoggingEnabled = sqlDurationLoggingEnabled;
    }

    public long getSlowSqlThresholdMs() {
        return slowSqlThresholdMs;
    }

    public void setSlowSqlThresholdMs(long slowSqlThresholdMs) {
        this.slowSqlThresholdMs = slowSqlThresholdMs;
    }

    public String getServiceVersion() {
        return serviceVersion;
    }

    public void setServiceVersion(String serviceVersion) {
        this.serviceVersion = serviceVersion;
    }

    public String getEnvironment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }
}
