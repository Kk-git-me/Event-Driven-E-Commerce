package com.ecommerce.payment.service;

import com.ecommerce.events.DomainEvent;
import com.ecommerce.events.PaymentCompletedEvent;
import com.ecommerce.events.PaymentFailedEvent;
import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.payment.domain.*;
import com.ecommerce.payment.provider.PaymentGatewayProvider;
import com.ecommerce.payment.repository.OutboxEventRepository;
import com.ecommerce.payment.repository.PaymentAttemptRepository;
import com.ecommerce.payment.repository.PaymentRefundRepository;
import com.ecommerce.payment.repository.PaymentWebhookRepository;
import com.ecommerce.payment.security.WebhookSignatureVerifier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentServiceImpl implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

    private final PaymentAttemptRepository attemptRepository;
    private final PaymentWebhookRepository webhookRepository;
    private final PaymentRefundRepository refundRepository;
    private final OutboxEventRepository outboxRepository;
    private final PaymentGatewayProvider gatewayProvider;
    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;

    public PaymentServiceImpl(PaymentAttemptRepository attemptRepository,
                              PaymentWebhookRepository webhookRepository,
                              PaymentRefundRepository refundRepository,
                              OutboxEventRepository outboxRepository,
                              PaymentGatewayProvider gatewayProvider,
                              WebhookSignatureVerifier signatureVerifier,
                              ObjectMapper objectMapper) {
        this.attemptRepository = attemptRepository;
        this.webhookRepository = webhookRepository;
        this.refundRepository = refundRepository;
        this.outboxRepository = outboxRepository;
        this.gatewayProvider = gatewayProvider;
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public PaymentAttemptEntity processPayment(UUID orderId, BigDecimal amount, String currency, String idempotencyKey, UUID correlationId, UUID causationId) {
        // 1. Idempotency Check: reuse existing attempt if key was already processed
        Optional<PaymentAttemptEntity> existing = attemptRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("Payment attempt with idempotency key {} already exists, returning existing result", idempotencyKey);
            return existing.get();
        }

        Instant now = Instant.now();
        UUID attemptId = UUID.randomUUID();

        // 2. Persist attempt before calling the provider as required by AGENTS.md
        PaymentAttemptEntity attempt = new PaymentAttemptEntity(
                attemptId,
                orderId,
                idempotencyKey,
                amount,
                currency != null ? currency : "USD",
                PaymentStatus.PENDING,
                "SANDBOX",
                now,
                now
        );
        attempt = attemptRepository.saveAndFlush(attempt);
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                ObservabilityMdc.EVENT_ACTION, "payment.initiated",
                ObservabilityMdc.ORDER_ID, orderId.toString(),
                ObservabilityMdc.PAYMENT_ID, attemptId.toString()))) {
            log.info("Payment initiated: attemptId={} orderId={} amount={} currency={}",
                    attemptId, orderId, amount, attempt.getCurrency());
        }

        // 3. Call the provider with the unique idempotency key
        PaymentGatewayProvider.PaymentGatewayResult result = gatewayProvider.charge(attemptId, amount, currency, idempotencyKey);

        // 4. Update attempt state based on outcome
        attempt.setUpdatedAt(Instant.now());
        if (result.status() == PaymentGatewayProvider.PaymentGatewayResult.Status.SUCCESS) {
            attempt.setStatus(PaymentStatus.SUCCESS);
            attempt.setProviderPaymentId(result.providerPaymentId());

            // Emit PaymentCompletedEvent via Outbox in same transaction
            PaymentCompletedEvent completedEvent = new PaymentCompletedEvent(
                    UUID.randomUUID(),
                    "PaymentCompleted",
                    1,
                    now,
                    "Order",
                    orderId.toString(),
                    correlationId != null ? correlationId : orderId,
                    causationId,
                    orderId,
                    attemptId,
                    result.providerPaymentId(),
                    amount
            );
            saveOutbox(completedEvent, orderId.toString(), "payment");
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                    ObservabilityMdc.EVENT_ACTION, "payment.succeeded",
                    ObservabilityMdc.ORDER_ID, orderId.toString(),
                    ObservabilityMdc.PAYMENT_ID, attemptId.toString()))) {
                log.info("Payment attempt {} succeeded for order {} providerRef={}",
                        attemptId, orderId, result.providerPaymentId());
            }

        } else if (result.status() == PaymentGatewayProvider.PaymentGatewayResult.Status.FAILED) {
            attempt.setStatus(PaymentStatus.FAILED);
            attempt.setFailureReason(result.failureReason());

            // Emit PaymentFailedEvent via Outbox
            PaymentFailedEvent failedEvent = new PaymentFailedEvent(
                    UUID.randomUUID(),
                    "PaymentFailed",
                    1,
                    now,
                    "Order",
                    orderId.toString(),
                    correlationId != null ? correlationId : orderId,
                    causationId,
                    orderId,
                    attemptId,
                    result.failureReason()
            );
            saveOutbox(failedEvent, orderId.toString(), "payment");
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                    ObservabilityMdc.EVENT_ACTION, "payment.failed",
                    ObservabilityMdc.ORDER_ID, orderId.toString(),
                    ObservabilityMdc.PAYMENT_ID, attemptId.toString()))) {
                log.warn("Payment attempt {} failed for order {}: {}", attemptId, orderId, result.failureReason());
            }

        } else {
            // TIMEOUT / UNKNOWN: never assume failure, mark UNKNOWN and await reconciliation
            attempt.setStatus(PaymentStatus.UNKNOWN);
            attempt.setProviderPaymentId(result.providerPaymentId());
            attempt.setFailureReason("Provider timeout or ambiguous response: " + result.failureReason());
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(java.util.Map.of(
                    ObservabilityMdc.EVENT_ACTION, "payment.reconciliation.required",
                    ObservabilityMdc.ORDER_ID, orderId.toString(),
                    ObservabilityMdc.PAYMENT_ID, attemptId.toString()))) {
                log.warn("Payment attempt {} resulted in UNKNOWN state for order {}. Awaiting reconciliation/webhook.", attemptId, orderId);
            }
        }

        return attemptRepository.save(attempt);
    }

    @Override
    @Transactional
    public PaymentAttemptEntity handleWebhook(String webhookEventId, String signature, String payloadJson) {
        // 1. Verify HMAC-SHA256 signature
        if (!signatureVerifier.verifySignature(payloadJson, signature)) {
            throw new SecurityException("Invalid webhook signature");
        }

        // 2. Deduplicate webhook event ID
        Optional<PaymentWebhookEntity> existingWebhook = webhookRepository.findByWebhookEventId(webhookEventId);
        if (existingWebhook.isPresent()) {
            log.info("Webhook event {} already received and processed (idempotent)", webhookEventId);
            try {
                JsonNode root = objectMapper.readTree(payloadJson);
                UUID orderId = UUID.fromString(root.get("orderId").asString());
                return attemptRepository.findByOrderId(orderId)
                        .orElseThrow(() -> new NoSuchElementException("Payment attempt not found for order: " + orderId));
            } catch (Exception e) {
                throw new RuntimeException("Error reading webhook payload", e);
            }
        }

        // 3. Persist webhook receipt
        PaymentWebhookEntity webhookReceipt = new PaymentWebhookEntity(
                UUID.randomUUID(),
                webhookEventId,
                signature,
                payloadJson,
                true,
                Instant.now()
        );
        webhookRepository.save(webhookReceipt);

        // 4. Parse payload and update payment attempt
        try {
            JsonNode root = objectMapper.readTree(payloadJson);
            UUID orderId = UUID.fromString(root.get("orderId").asString());
            String eventType = root.get("eventType").asString(); // "PAYMENT_SUCCESS" or "PAYMENT_FAILED"
            String providerPaymentId = root.has("providerPaymentId") ? root.get("providerPaymentId").asString() : null;

            PaymentAttemptEntity attempt = attemptRepository.findByOrderId(orderId)
                    .orElseThrow(() -> new NoSuchElementException("Payment attempt not found for order: " + orderId));

            Instant now = Instant.now();
            attempt.setUpdatedAt(now);

            if ("PAYMENT_SUCCESS".equalsIgnoreCase(eventType) && attempt.getStatus() != PaymentStatus.SUCCESS) {
                attempt.setStatus(PaymentStatus.SUCCESS);
                attempt.setProviderPaymentId(providerPaymentId);
                PaymentCompletedEvent event = new PaymentCompletedEvent(
                        UUID.randomUUID(),
                        "PaymentCompleted",
                        1,
                        now,
                        "Order",
                        orderId.toString(),
                        orderId,
                        null,
                        orderId,
                        attempt.getId(),
                        providerPaymentId,
                        attempt.getAmount()
                );
                saveOutbox(event, orderId.toString(), "payment");
            } else if ("PAYMENT_FAILED".equalsIgnoreCase(eventType) && attempt.getStatus() != PaymentStatus.FAILED) {
                attempt.setStatus(PaymentStatus.FAILED);
                attempt.setFailureReason("Webhook reported payment failure");
                PaymentFailedEvent event = new PaymentFailedEvent(
                        UUID.randomUUID(),
                        "PaymentFailed",
                        1,
                        now,
                        "Order",
                        orderId.toString(),
                        orderId,
                        null,
                        orderId,
                        attempt.getId(),
                        "Webhook reported payment failure"
                );
                saveOutbox(event, orderId.toString(), "payment");
            }

            return attemptRepository.save(attempt);
        } catch (Exception e) {
            throw new RuntimeException("Failed to process webhook payload", e);
        }
    }

    @Override
    @Transactional
    public PaymentRefundEntity refundPayment(UUID orderId, BigDecimal amount, String reason) {
        PaymentAttemptEntity attempt = attemptRepository.findByOrderId(orderId)
                .orElseThrow(() -> new NoSuchElementException("Payment attempt not found for order: " + orderId));

        if (attempt.getStatus() != PaymentStatus.SUCCESS) {
            throw new IllegalStateException("Cannot refund payment in status: " + attempt.getStatus());
        }

        UUID refundId = UUID.randomUUID();
        String idempotencyKey = "refund-" + attempt.getId();

        PaymentGatewayProvider.PaymentGatewayResult result = gatewayProvider.refund(
                attempt.getProviderPaymentId(),
                amount,
                idempotencyKey
        );

        PaymentRefundEntity refund = new PaymentRefundEntity(
                refundId,
                attempt.getId(),
                orderId,
                amount,
                result.status() == PaymentGatewayProvider.PaymentGatewayResult.Status.SUCCESS ? PaymentStatus.REFUNDED : PaymentStatus.FAILED,
                reason,
                Instant.now()
        );
        refund.setProviderRefundId(result.providerPaymentId());
        PaymentRefundEntity savedRefund = refundRepository.save(refund);

        if (savedRefund.getStatus() == PaymentStatus.REFUNDED) {
            attempt.setStatus(PaymentStatus.REFUNDED);
            attempt.setUpdatedAt(Instant.now());
            attemptRepository.save(attempt);
        }

        return savedRefund;
    }

    @Override
    @Transactional
    public PaymentAttemptEntity reconcileUnknownPayment(UUID paymentAttemptId) {
        PaymentAttemptEntity attempt = attemptRepository.findById(paymentAttemptId)
                .orElseThrow(() -> new NoSuchElementException("Payment attempt not found: " + paymentAttemptId));

        if (attempt.getStatus() != PaymentStatus.UNKNOWN) {
            return attempt;
        }

        PaymentGatewayProvider.PaymentGatewayResult result = gatewayProvider.queryStatus(attempt.getProviderPaymentId());
        if (result.status() == PaymentGatewayProvider.PaymentGatewayResult.Status.SUCCESS) {
            attempt.setStatus(PaymentStatus.SUCCESS);
            attempt.setUpdatedAt(Instant.now());
            PaymentCompletedEvent event = new PaymentCompletedEvent(
                    UUID.randomUUID(),
                    "PaymentCompleted",
                    1,
                    Instant.now(),
                    "Order",
                    attempt.getOrderId().toString(),
                    attempt.getOrderId(),
                    null,
                    attempt.getOrderId(),
                    attempt.getId(),
                    attempt.getProviderPaymentId(),
                    attempt.getAmount()
            );
            saveOutbox(event, attempt.getOrderId().toString(), "payment");
        }
        return attemptRepository.save(attempt);
    }

    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
        try {
            String payloadJson = objectMapper.writeValueAsString(event);
            OutboxEventEntity outbox = new OutboxEventEntity(
                    event.eventId(),
                    aggregateType,
                    aggregateId,
                    event.eventType(),
                    payloadJson,
                    Instant.now()
            );
            outboxRepository.save(outbox);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize outbox event: " + event.eventType(), e);
        }
    }
}
