package com.ecommerce.observability;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration switches for shared platform logging, method tracing, SQL instrumentation,
 * and environment-aware security/redaction visibility.
 */
@ConfigurationProperties(prefix = "observability")
public class ObservabilityProperties {

    private boolean enabled = true;
    private boolean functionLoggingEnabled = true;
    private boolean sqlDurationLoggingEnabled = true;
    private long slowSqlThresholdMs = 200L;
    private String serviceVersion = "0.0.1-SNAPSHOT";
    private String environment = "local";

    /**
     * When true (default in non-local/production environments), secrets, tokens, PII, and sensitive fields are redacted.
     * When false (default in local development), full diagnostic fields remain visible.
     */
    private boolean redactionEnabled = false;
    private boolean logFunctionArguments = true;
    private boolean logPayloads = true;
    private boolean logHeaders = true;
    private boolean logSqlWithBindings = true;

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

    public boolean isRedactionEnabled() {
        return redactionEnabled;
    }

    public void setRedactionEnabled(boolean redactionEnabled) {
        this.redactionEnabled = redactionEnabled;
    }

    public boolean isLogFunctionArguments() {
        return logFunctionArguments;
    }

    public void setLogFunctionArguments(boolean logFunctionArguments) {
        this.logFunctionArguments = logFunctionArguments;
    }

    public boolean isLogPayloads() {
        return logPayloads;
    }

    public void setLogPayloads(boolean logPayloads) {
        this.logPayloads = logPayloads;
    }

    public boolean isLogHeaders() {
        return logHeaders;
    }

    public void setLogHeaders(boolean logHeaders) {
        this.logHeaders = logHeaders;
    }

    public boolean isLogSqlWithBindings() {
        return logSqlWithBindings;
    }

    public void setLogSqlWithBindings(boolean logSqlWithBindings) {
        this.logSqlWithBindings = logSqlWithBindings;
    }
}
