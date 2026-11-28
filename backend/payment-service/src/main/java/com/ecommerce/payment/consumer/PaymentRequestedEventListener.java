package com.ecommerce.payment.consumer;

import com.ecommerce.events.PaymentRequestedEvent;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.payment.domain.ProcessedEventEntity;
import com.ecommerce.payment.repository.ProcessedEventRepository;
import com.ecommerce.payment.service.PaymentService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
public class PaymentRequestedEventListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentRequestedEventListener.class);
    private static final String HANDLER_NAME = "PaymentRequestedHandler";

    private final PaymentService paymentService;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public PaymentRequestedEventListener(PaymentService paymentService,
                                         ProcessedEventRepository processedEventRepository,
                                         ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = {
            "${KAFKA_PAYMENT_REQUEST_TOPIC:commerce.payment.requests}",
            "${KAFKA_PAYMENT_REQUEST_OUTBOX_TOPIC:commerce.outbox.payment-request}"
    }, groupId = "payment-service-group")
    @Transactional
    public void onPaymentRequested(String payloadJson, Acknowledgment ack) {
        try {
            JsonNode root = objectMapper.readTree(payloadJson);
            if (root.isString()) {
                root = objectMapper.readTree(root.asString());
            }

            PaymentRequestedEvent event = objectMapper.treeToValue(root, PaymentRequestedEvent.class);
            UUID eventId = event.eventId();

            if (processedEventRepository.existsById(eventId)) {
                log.info("PaymentRequested event {} already processed, skipping (idempotent)", eventId);
                if (ack != null) ack.acknowledge();
                return;
            }

            log.info("Received PaymentRequestedEvent for orderId: {}, amount: {}", event.orderId(), event.amount());

            paymentService.processPayment(
                    event.orderId(),
                    event.amount(),
                    event.currency(),
                    event.idempotencyKey(),
                    event.correlationId(),
                    event.eventId()
            );

            processedEventRepository.save(new ProcessedEventEntity(eventId, HANDLER_NAME, Instant.now()));

            if (ack != null) {
                ack.acknowledge();
            }
        } catch (Exception e) {
            if (ObservabilityMdc.isLogPayloads()) {
                log.error("Failed to process PaymentRequestedEvent payload={}", payloadJson, e);
            } else {
                log.error("Failed to process PaymentRequestedEvent payloadLength={}",
                        payloadJson != null ? payloadJson.length() : 0, e);
            }
            ObservabilityMdc.markExceptionLogged(e);
            throw new RuntimeException("Error processing PaymentRequestedEvent", e);
        }
    }
}
