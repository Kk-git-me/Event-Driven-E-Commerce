package com.ecommerce.payment.web.dto;

import com.ecommerce.payment.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        UUID orderId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String providerPaymentId,
        String failureReason,
        Instant createdAt
) {}
