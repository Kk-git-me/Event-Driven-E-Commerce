package com.ecommerce.payment.provider;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentGatewayProvider {

    record PaymentGatewayResult(
            Status status,
            String providerPaymentId,
            String failureReason
    ) {
        public enum Status {
            SUCCESS,
            FAILED,
            TIMEOUT,
            UNKNOWN
        }
    }

    PaymentGatewayResult charge(UUID paymentAttemptId, BigDecimal amount, String currency, String idempotencyKey);

    PaymentGatewayResult refund(String providerPaymentId, BigDecimal amount, String idempotencyKey);

    PaymentGatewayResult queryStatus(String providerPaymentId);
}
