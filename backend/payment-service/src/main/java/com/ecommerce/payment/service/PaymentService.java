package com.ecommerce.payment.service;

import com.ecommerce.payment.domain.PaymentAttemptEntity;
import com.ecommerce.payment.domain.PaymentRefundEntity;
import com.ecommerce.payment.domain.PaymentStatus;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentService {

    PaymentAttemptEntity processPayment(UUID orderId, BigDecimal amount, String currency, String idempotencyKey, UUID correlationId, UUID causationId);

    PaymentAttemptEntity handleWebhook(String webhookEventId, String signature, String payloadJson);

    PaymentRefundEntity refundPayment(UUID orderId, BigDecimal amount, String reason);

    PaymentAttemptEntity reconcileUnknownPayment(UUID paymentAttemptId);
}
