package com.ecommerce.observability;

import io.micrometer.tracing.Tracer;
import jakarta.servlet.Filter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

/**
 * Auto-configuration enabling standardized correlation MDC, aspect-based function observability,
 * JDBC/SQL duration instrumentation, and Kafka observability across all microservices.
 */
@AutoConfiguration
@EnableConfigurationProperties(ObservabilityProperties.class)
@ConditionalOnProperty(prefix = "observability", name = "enabled", havingValue = "true", matchIfMissing = true)
@Import(KafkaObservabilityAutoConfiguration.class)
public class ObservabilityAutoConfiguration {

    public ObservabilityAutoConfiguration(ObservabilityProperties properties) {
        ObservabilityMdc.configureRuntimeFlags(
                properties.isRedactionEnabled(),
                properties.isLogPayloads(),
                properties.isLogHeaders()
        );
    }

    @Bean
    public ExecutionLoggingAspect executionLoggingAspect(ObservabilityProperties properties) {
        return new ExecutionLoggingAspect(properties);
    }

    @Bean
    public static DataSourceLoggingPostProcessor dataSourceLoggingPostProcessor(Environment environment) {
        return new DataSourceLoggingPostProcessor(environment);
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(Filter.class)
    public FilterRegistrationBean<MdcCorrelationFilter> mdcCorrelationFilter(ObjectProvider<Tracer> tracerProvider,
                                                                             ObservabilityProperties properties) {
        MdcCorrelationFilter filter = new MdcCorrelationFilter(tracerProvider.getIfAvailable(), properties);
        FilterRegistrationBean<MdcCorrelationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(filter.getOrder());
        registration.addUrlPatterns("/*");
        return registration;
    }
}
