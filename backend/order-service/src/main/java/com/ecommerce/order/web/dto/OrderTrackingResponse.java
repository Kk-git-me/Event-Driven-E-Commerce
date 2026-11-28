package com.ecommerce.order.web.dto;

import com.ecommerce.order.domain.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderTrackingResponse(
        UUID orderId,
        OrderStatus currentStatus,
        List<StatusTransition> timeline
) {
    public record StatusTransition(
            String fromStatus,
            String toStatus,
            String reason,
            Instant timestamp
    ) {}
}
