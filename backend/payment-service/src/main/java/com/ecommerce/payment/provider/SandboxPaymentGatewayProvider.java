package com.ecommerce.payment.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class SandboxPaymentGatewayProvider implements PaymentGatewayProvider {

    private static final Logger log = LoggerFactory.getLogger(SandboxPaymentGatewayProvider.class);

    @Override
    public PaymentGatewayResult charge(UUID paymentAttemptId, BigDecimal amount, String currency, String idempotencyKey) {
        log.info("Sandbox charging: attempt={}, amount={} {}, idempotencyKey={}", paymentAttemptId, amount, currency, idempotencyKey);

        // Simulation hooks: negative or zero amount fails
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return new PaymentGatewayResult(
                    PaymentGatewayResult.Status.FAILED,
                    null,
                    "Invalid charge amount"
            );
        }

        // Special simulation: if idempotency key contains 'sim-timeout', treat as TIMEOUT / UNKNOWN
        if (idempotencyKey.contains("sim-timeout")) {
            log.warn("Sandbox simulating payment timeout for idempotencyKey: {}", idempotencyKey);
            return new PaymentGatewayResult(
                    PaymentGatewayResult.Status.TIMEOUT,
                    "sandbox_unknown_" + UUID.randomUUID(),
                    "Provider timeout waiting for transaction response"
            );
        }

        // Special simulation: if idempotency key contains 'sim-fail', treat as card declined
        if (idempotencyKey.contains("sim-fail")) {
            log.warn("Sandbox simulating card declined for idempotencyKey: {}", idempotencyKey);
            return new PaymentGatewayResult(
                    PaymentGatewayResult.Status.FAILED,
                    "sandbox_declined_" + UUID.randomUUID(),
                    "Card declined (insufficient funds)"
            );
        }

        // Default: Successful payment
        String providerPaymentId = "sandbox_ch_" + UUID.randomUUID();
        return new PaymentGatewayResult(
                PaymentGatewayResult.Status.SUCCESS,
                providerPaymentId,
                null
        );
    }

    @Override
    public PaymentGatewayResult refund(String providerPaymentId, BigDecimal amount, String idempotencyKey) {
        log.info("Sandbox refunding: providerPaymentId={}, amount={}", providerPaymentId, amount);
        return new PaymentGatewayResult(
                PaymentGatewayResult.Status.SUCCESS,
                "sandbox_ref_" + UUID.randomUUID(),
                null
        );
    }

    @Override
    public PaymentGatewayResult queryStatus(String providerPaymentId) {
        log.info("Sandbox querying status for providerPaymentId={}", providerPaymentId);
        return new PaymentGatewayResult(
                PaymentGatewayResult.Status.SUCCESS,
                providerPaymentId,
                null
        );
    }
}
