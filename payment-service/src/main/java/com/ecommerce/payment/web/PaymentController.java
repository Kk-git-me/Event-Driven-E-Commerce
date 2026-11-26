package com.ecommerce.payment.web;

import com.ecommerce.payment.domain.PaymentAttemptEntity;
import com.ecommerce.payment.domain.PaymentRefundEntity;
import com.ecommerce.payment.service.PaymentService;
import com.ecommerce.payment.web.dto.PaymentRequest;
import com.ecommerce.payment.web.dto.PaymentResponse;
import com.ecommerce.payment.web.dto.RefundRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/charge")
    public ResponseEntity<PaymentResponse> charge(@Valid @RequestBody PaymentRequest request) {
        PaymentAttemptEntity attempt = paymentService.processPayment(
                request.orderId(),
                request.amount(),
                request.currency(),
                request.idempotencyKey(),
                UUID.randomUUID(),
                null
        );
        return ResponseEntity.ok(toResponse(attempt));
    }

    @PostMapping("/webhook")
    public ResponseEntity<PaymentResponse> webhook(
            @RequestHeader("X-Signature") String signature,
            @RequestHeader(value = "X-Webhook-Event-Id", required = false) String webhookEventId,
            @RequestBody String payloadJson) {
        String eventId = (webhookEventId != null && !webhookEventId.isBlank()) ? webhookEventId : UUID.randomUUID().toString();
        PaymentAttemptEntity attempt = paymentService.handleWebhook(eventId, signature, payloadJson);
        return ResponseEntity.ok(toResponse(attempt));
    }

    @PostMapping("/order/{orderId}/refund")
    public ResponseEntity<PaymentRefundEntity> refund(@PathVariable UUID orderId,
                                                      @Valid @RequestBody RefundRequest request) {
        PaymentRefundEntity refund = paymentService.refundPayment(orderId, request.amount(), request.reason());
        return ResponseEntity.ok(refund);
    }

    private PaymentResponse toResponse(PaymentAttemptEntity attempt) {
        return new PaymentResponse(
                attempt.getId(),
                attempt.getOrderId(),
                attempt.getAmount(),
                attempt.getCurrency(),
                attempt.getStatus(),
                attempt.getProviderPaymentId(),
                attempt.getFailureReason(),
                attempt.getCreatedAt()
        );
    }
}
