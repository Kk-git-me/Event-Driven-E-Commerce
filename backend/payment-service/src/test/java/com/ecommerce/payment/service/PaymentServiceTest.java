package com.ecommerce.payment.service;

import com.ecommerce.payment.domain.OutboxEventEntity;
import com.ecommerce.payment.domain.PaymentAttemptEntity;
import com.ecommerce.payment.domain.PaymentStatus;
import com.ecommerce.payment.domain.PaymentWebhookEntity;
import com.ecommerce.payment.provider.PaymentGatewayProvider;
import com.ecommerce.payment.repository.OutboxEventRepository;
import com.ecommerce.payment.repository.PaymentAttemptRepository;
import com.ecommerce.payment.repository.PaymentRefundRepository;
import com.ecommerce.payment.repository.PaymentWebhookRepository;
import com.ecommerce.payment.security.WebhookSignatureVerifier;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentAttemptRepository attemptRepository;
    @Mock
    private PaymentWebhookRepository webhookRepository;
    @Mock
    private PaymentRefundRepository refundRepository;
    @Mock
    private OutboxEventRepository outboxRepository;
    @Mock
    private PaymentGatewayProvider gatewayProvider;

    private WebhookSignatureVerifier signatureVerifier;
    private PaymentService paymentService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        signatureVerifier = new WebhookSignatureVerifier("test-secret-key-for-hmac-sha256-32chars");
        objectMapper = JsonMapper.builder().build();
        paymentService = new PaymentServiceImpl(
                attemptRepository,
                webhookRepository,
                refundRepository,
                outboxRepository,
                gatewayProvider,
                signatureVerifier,
                objectMapper
        );
    }

    @Test
    @DisplayName("Should return existing payment attempt when idempotency key is reused")
    void testPaymentIdempotency() {
        UUID orderId = UUID.randomUUID();
        String idempotencyKey = "order-" + orderId;
        PaymentAttemptEntity existing = new PaymentAttemptEntity(
                UUID.randomUUID(), orderId, idempotencyKey, BigDecimal.TEN, "USD",
                PaymentStatus.SUCCESS, "SANDBOX", Instant.now(), Instant.now()
        );

        when(attemptRepository.findByIdempotencyKey(idempotencyKey)).thenReturn(Optional.of(existing));

        PaymentAttemptEntity result = paymentService.processPayment(
                orderId, BigDecimal.TEN, "USD", idempotencyKey, null, null
        );

        assertEquals(existing.getId(), result.getId());
        verify(gatewayProvider, never()).charge(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Should persist attempt before calling provider and emit PaymentCompleted outbox event on success")
    void testSuccessfulPaymentFlow() {
        UUID orderId = UUID.randomUUID();
        String idempotencyKey = "order-" + orderId;
        BigDecimal amount = new BigDecimal("49.99");

        when(attemptRepository.findByIdempotencyKey(idempotencyKey)).thenReturn(Optional.empty());
        when(attemptRepository.saveAndFlush(any(PaymentAttemptEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(attemptRepository.save(any(PaymentAttemptEntity.class))).thenAnswer(i -> i.getArgument(0));

        when(gatewayProvider.charge(any(), eq(amount), eq("USD"), eq(idempotencyKey)))
                .thenReturn(new PaymentGatewayProvider.PaymentGatewayResult(
                        PaymentGatewayProvider.PaymentGatewayResult.Status.SUCCESS,
                        "sandbox_ch_12345",
                        null
                ));

        PaymentAttemptEntity attempt = paymentService.processPayment(
                orderId, amount, "USD", idempotencyKey, null, null
        );

        assertEquals(PaymentStatus.SUCCESS, attempt.getStatus());
        assertEquals("sandbox_ch_12345", attempt.getProviderPaymentId());

        ArgumentCaptor<OutboxEventEntity> outboxCaptor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxRepository).save(outboxCaptor.capture());
        assertEquals("PaymentCompleted", outboxCaptor.getValue().getType());
        assertEquals(orderId.toString(), outboxCaptor.getValue().getAggregateId());
    }

    @Test
    @DisplayName("Should treat timeouts as UNKNOWN, avoid recharge, and never assume failure")
    void testTimeoutLeadsToUnknownState() {
        UUID orderId = UUID.randomUUID();
        String idempotencyKey = "order-timeout-" + orderId;
        BigDecimal amount = new BigDecimal("49.99");

        when(attemptRepository.findByIdempotencyKey(idempotencyKey)).thenReturn(Optional.empty());
        when(attemptRepository.saveAndFlush(any(PaymentAttemptEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(attemptRepository.save(any(PaymentAttemptEntity.class))).thenAnswer(i -> i.getArgument(0));

        when(gatewayProvider.charge(any(), eq(amount), eq("USD"), eq(idempotencyKey)))
                .thenReturn(new PaymentGatewayProvider.PaymentGatewayResult(
                        PaymentGatewayProvider.PaymentGatewayResult.Status.TIMEOUT,
                        "sandbox_unknown_999",
                        "Provider timeout"
                ));

        PaymentAttemptEntity attempt = paymentService.processPayment(
                orderId, amount, "USD", idempotencyKey, null, null
        );

        assertEquals(PaymentStatus.UNKNOWN, attempt.getStatus());
        // Verify PaymentFailed was NOT emitted
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("Webhook handler should verify signature and reject unauthorized payload")
    void testWebhookRejectsInvalidSignature() {
        assertThrows(SecurityException.class, () ->
                paymentService.handleWebhook("evt_1", "bad_sig", "{}")
        );
    }

    @Test
    @DisplayName("Webhook handler should be idempotent when receiving duplicate webhook event IDs")
    void testWebhookDeduplication() {
        String webhookEventId = "evt_dedup_123";
        UUID orderId = UUID.randomUUID();
        String payload = "{\"orderId\":\"" + orderId + "\", \"eventType\":\"PAYMENT_SUCCESS\"}";
        String validSig = signatureVerifier.computeSignature(payload);

        PaymentWebhookEntity existingReceipt = new PaymentWebhookEntity(
                UUID.randomUUID(), webhookEventId, validSig, payload, true, Instant.now()
        );
        when(webhookRepository.findByWebhookEventId(webhookEventId)).thenReturn(Optional.of(existingReceipt));

        PaymentAttemptEntity attempt = new PaymentAttemptEntity(
                UUID.randomUUID(), orderId, "key1", BigDecimal.TEN, "USD",
                PaymentStatus.SUCCESS, "SANDBOX", Instant.now(), Instant.now()
        );
        when(attemptRepository.findByOrderId(orderId)).thenReturn(Optional.of(attempt));

        PaymentAttemptEntity result = paymentService.handleWebhook(webhookEventId, validSig, payload);

        assertEquals(orderId, result.getOrderId());
        verify(webhookRepository, never()).save(any());
    }
}
