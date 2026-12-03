package com.ecommerce.observability;

import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.kafka.support.ProducerListener;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Instruments Spring Kafka listeners, producers, retries, and dead-letter routing
 * with correlation/trace MDC propagation and safe metadata logging (never logging raw payloads).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({KafkaTemplate.class, AbstractKafkaListenerContainerFactory.class})
public class KafkaObservabilityAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(KafkaObservabilityAutoConfiguration.class);

    @Bean
    public ProducerListener<Object, Object> observabilityProducerListener() {
        return new ProducerListener<>() {
            @Override
            public void onSuccess(ProducerRecord<Object, Object> record, RecordMetadata metadata) {
                if (metadata == null) {
                    return;
                }
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                        ObservabilityMdc.EVENT_ACTION, "kafka.message.published",
                        ObservabilityMdc.KAFKA_TOPIC, metadata.topic(),
                        ObservabilityMdc.KAFKA_PARTITION, String.valueOf(metadata.partition()),
                        ObservabilityMdc.KAFKA_OFFSET, String.valueOf(metadata.offset())))) {
                    if (ObservabilityMdc.isLogPayloads() && record != null) {
                        log.info("Kafka message published: topic={} partition={} offset={} key={} payload={}",
                                metadata.topic(), metadata.partition(), metadata.offset(),
                                ObservabilityMdc.summarizeValue(record.key()),
                                ObservabilityMdc.summarizeValue(record.value()));
                    } else {
                        log.info("Kafka message published: topic={} partition={} offset={}",
                                metadata.topic(), metadata.partition(), metadata.offset());
                    }
                }
            }

            @Override
            public void onError(ProducerRecord<Object, Object> record, RecordMetadata metadata, Exception exception) {
                String topic = metadata != null ? metadata.topic() : (record != null ? record.topic() : "unknown");
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                        ObservabilityMdc.EVENT_ACTION, "kafka.message.publish.failed",
                        ObservabilityMdc.KAFKA_TOPIC, topic))) {
                    log.error("Kafka publish failed: topic={}", topic, exception);
                    ObservabilityMdc.markExceptionLogged(exception);
                }
            }
        };
    }

    @Bean
    public static BeanPostProcessor kafkaContainerFactoryObservabilityPostProcessor(ObjectProvider<Tracer> tracerProvider,
                                                                                      ObjectProvider<ObjectMapper> mapperProvider,
                                                                                      ObjectProvider<ObservabilityProperties> propertiesProvider) {
        RecordInterceptor<Object, Object> interceptor = new KafkaMdcRecordInterceptor(tracerProvider, mapperProvider, propertiesProvider);
        RetryListener retryListener = new KafkaRetryObservabilityListener();

        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> factory) {
                    @SuppressWarnings("unchecked")
                    AbstractKafkaListenerContainerFactory<?, Object, Object> typed =
                            (AbstractKafkaListenerContainerFactory<?, Object, Object>) factory;
                    typed.setRecordInterceptor(interceptor);
                } else if (bean instanceof DefaultErrorHandler errorHandler) {
                    errorHandler.setRetryListeners(retryListener);
                }
                return bean;
            }
        };
    }

    static final class KafkaMdcRecordInterceptor implements RecordInterceptor<Object, Object> {

        private static final int MAX_TRACKED_RECORDS = 4096;
        private final Map<ConsumerRecord<Object, Object>, Long> recordStartNanos =
                Collections.synchronizedMap(new IdentityHashMap<>());
        private final Map<ConsumerRecord<Object, Object>, java.util.List<String>> extractedMdcKeys =
                Collections.synchronizedMap(new IdentityHashMap<>());
        private final ObjectProvider<Tracer> tracerProvider;
        private final ObjectProvider<ObjectMapper> objectMapperProvider;
        private final ObjectProvider<ObservabilityProperties> propertiesProvider;
        private volatile ObjectMapper fallbackMapper;

        KafkaMdcRecordInterceptor(ObjectProvider<Tracer> tracerProvider,
                                  ObjectProvider<ObjectMapper> objectMapperProvider,
                                  ObjectProvider<ObservabilityProperties> propertiesProvider) {
            this.tracerProvider = tracerProvider;
            this.objectMapperProvider = objectMapperProvider;
            this.propertiesProvider = propertiesProvider;
        }

        @Override
        public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                        Consumer<Object, Object> consumer) {
            if (recordStartNanos.size() >= MAX_TRACKED_RECORDS) {
                recordStartNanos.clear();
                extractedMdcKeys.clear();
            }
            recordStartNanos.put(record, System.nanoTime());
            MDC.put(ObservabilityMdc.KAFKA_TOPIC, record.topic());
            MDC.put(ObservabilityMdc.KAFKA_PARTITION, String.valueOf(record.partition()));
            MDC.put(ObservabilityMdc.KAFKA_OFFSET, String.valueOf(record.offset()));

            String headerCorrelation = headerValue(record, "correlationId");
            if (headerCorrelation == null) {
                headerCorrelation = headerValue(record, ObservabilityMdc.HEADER_CORRELATION_ID);
            }
            applySafePayloadMetadata(record, headerCorrelation);
            ObservabilityMdc.applyTraceparentIfMissing(headerValue(record, ObservabilityMdc.HEADER_TRACEPARENT));
            ObservabilityMdc.syncTraceContext(tracerProvider.getIfAvailable());

            if (log.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("kafka.message.consumed")) {
                    if (ObservabilityMdc.isLogPayloads()) {
                        log.debug("Consuming Kafka record: topic={} partition={} offset={} key={} eventType={} eventId={} payload={}",
                                record.topic(), record.partition(), record.offset(),
                                ObservabilityMdc.summarizeValue(record.key()),
                                MDC.get(ObservabilityMdc.EVENT_TYPE),
                                MDC.get(ObservabilityMdc.EVENT_ID),
                                ObservabilityMdc.summarizeValue(record.value()));
                    } else {
                        log.debug("Consuming Kafka record: topic={} partition={} offset={} eventType={} eventId={}",
                                record.topic(), record.partition(), record.offset(),
                                MDC.get(ObservabilityMdc.EVENT_TYPE),
                                MDC.get(ObservabilityMdc.EVENT_ID));
                    }
                }
            }
            return record;
        }

        @Override
        public void success(ConsumerRecord<Object, Object> record, Consumer<Object, Object> consumer) {
            Long start = recordStartNanos.get(record);
            if (start != null) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("kafka.message.consumed", start)) {
                    log.info("Kafka record processed: topic={} partition={} offset={} eventType={} eventId={} durationMs={}",
                            record.topic(), record.partition(), record.offset(),
                            MDC.get(ObservabilityMdc.EVENT_TYPE),
                            MDC.get(ObservabilityMdc.EVENT_ID),
                            MDC.get(ObservabilityMdc.DURATION_MS));
                }
            }
        }

        @Override
        public void failure(ConsumerRecord<Object, Object> record, Exception exception, Consumer<Object, Object> consumer) {
            Long start = recordStartNanos.get(record);
            long startNanos = start != null ? start : System.nanoTime();
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("kafka.message.processing.failed", startNanos)) {
                if (!ObservabilityMdc.isExceptionLogged(exception)) {
                    if (ObservabilityMdc.isLogPayloads()) {
                        log.error("Kafka record processing failed: topic={} partition={} offset={} eventType={} eventId={} payload={}",
                                record.topic(), record.partition(), record.offset(),
                                MDC.get(ObservabilityMdc.EVENT_TYPE),
                                MDC.get(ObservabilityMdc.EVENT_ID),
                                ObservabilityMdc.summarizeValue(record.value()),
                                exception);
                    } else {
                        log.error("Kafka record processing failed: topic={} partition={} offset={} eventType={} eventId={}",
                                record.topic(), record.partition(), record.offset(),
                                MDC.get(ObservabilityMdc.EVENT_TYPE),
                                MDC.get(ObservabilityMdc.EVENT_ID),
                                exception);
                    }
                    ObservabilityMdc.markExceptionLogged(exception);
                }
            }
        }

        @Override
        public void afterRecord(ConsumerRecord<Object, Object> record, Consumer<Object, Object> consumer) {
            recordStartNanos.remove(record);
            java.util.List<String> dynamicKeys = extractedMdcKeys.remove(record);
            if (dynamicKeys != null) {
                for (String key : dynamicKeys) {
                    MDC.remove(key);
                }
            }
            MDC.remove(ObservabilityMdc.KAFKA_TOPIC);
            MDC.remove(ObservabilityMdc.KAFKA_PARTITION);
            MDC.remove(ObservabilityMdc.KAFKA_OFFSET);
            MDC.remove(ObservabilityMdc.CORRELATION_ID);
            MDC.remove(ObservabilityMdc.TRANSACTION_ID);
            MDC.remove(ObservabilityMdc.TRACE_ID);
            MDC.remove(ObservabilityMdc.SPAN_ID);
            MDC.remove(ObservabilityMdc.EVENT_ID);
            MDC.remove(ObservabilityMdc.EVENT_TYPE);
        }

        private void applySafePayloadMetadata(ConsumerRecord<Object, Object> record, String headerCorrelation) {
            String correlation = headerCorrelation;
            Object value = record.value();
            if (value instanceof String jsonText && !jsonText.isBlank()) {
                try {
                    ObjectMapper mapper = objectMapperProvider.getIfAvailable();
                    if (mapper == null) {
                        if (fallbackMapper == null) {
                            fallbackMapper = new ObjectMapper();
                        }
                        mapper = fallbackMapper;
                    }
                    JsonNode root = mapper.readTree(jsonText);
                    if (root.isString()) {
                        root = mapper.readTree(root.asString());
                    }
                    if (root != null && root.isObject()) {
                        if (root.hasNonNull("eventId")) {
                            MDC.put(ObservabilityMdc.EVENT_ID, root.get("eventId").asString());
                        }
                        if (root.hasNonNull("eventType")) {
                            MDC.put(ObservabilityMdc.EVENT_TYPE, root.get("eventType").asString());
                        }
                        if (correlation == null && root.hasNonNull("correlationId")) {
                            correlation = root.get("correlationId").asString();
                        }
                        ObservabilityProperties props = propertiesProvider.getIfAvailable();
                        Map<String, String> mappings = props != null ? props.getMdcParameterMappings() : Map.of();
                        if (!mappings.isEmpty()) {
                            java.util.List<String> added = new java.util.ArrayList<>();
                            for (Map.Entry<String, String> entry : mappings.entrySet()) {
                                JsonNode fieldNode = root.get(entry.getKey());
                                if (fieldNode != null && !fieldNode.isNull() && fieldNode.isValueNode()) {
                                    MDC.put(entry.getValue(), fieldNode.asString());
                                    added.add(entry.getValue());
                                }
                            }
                            if (!added.isEmpty()) {
                                extractedMdcKeys.put(record, added);
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // Malformed JSON will be handled and logged safely at listener error boundary
                }
            }
            ObservabilityMdc.putCorrelationId(correlation);
        }

        private static String headerValue(ConsumerRecord<Object, Object> record, String key) {
            Header header = record.headers().lastHeader(key);
            if (header == null || header.value() == null) {
                return null;
            }
            return new String(header.value(), StandardCharsets.UTF_8);
        }
    }

    static final class KafkaRetryObservabilityListener implements RetryListener {

        @Override
        public void failedDelivery(ConsumerRecord<?, ?> record, Exception ex, int deliveryAttempt) {
            if (record == null) {
                return;
            }
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                    ObservabilityMdc.EVENT_ACTION, "kafka.message.retrying",
                    ObservabilityMdc.KAFKA_TOPIC, record.topic(),
                    ObservabilityMdc.KAFKA_PARTITION, String.valueOf(record.partition()),
                    ObservabilityMdc.KAFKA_OFFSET, String.valueOf(record.offset())))) {
                log.warn("Retrying Kafka record delivery: topic={} partition={} offset={} attempt={} errorType={}",
                        record.topic(), record.partition(), record.offset(), deliveryAttempt,
                        ex != null ? ex.getClass().getSimpleName() : "Unknown");
            }
        }

        @Override
        public void recovered(ConsumerRecord<?, ?> record, Exception ex) {
            if (record == null) {
                return;
            }
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                    ObservabilityMdc.EVENT_ACTION, "kafka.message.dead_lettered",
                    ObservabilityMdc.KAFKA_TOPIC, record.topic(),
                    ObservabilityMdc.KAFKA_PARTITION, String.valueOf(record.partition()),
                    ObservabilityMdc.KAFKA_OFFSET, String.valueOf(record.offset())))) {
                log.error("Kafka record routed to dead-letter recovery after retries exhausted: topic={} partition={} offset={}",
                        record.topic(), record.partition(), record.offset(), ex);
                ObservabilityMdc.markExceptionLogged(ex);
            }
        }
    }
}
