package com.ecommerce.order.service;

import com.ecommerce.observability.ObservabilityMdc;
import com.ecommerce.order.domain.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class OrderTrackingStreamService {

    private static final Logger log = LoggerFactory.getLogger(OrderTrackingStreamService.class);
    private static final Long DEFAULT_TIMEOUT = 30 * 60 * 1000L; // 30 minutes

    private final Map<UUID, List<SseEmitter>> orderEmitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID orderId) {
        SseEmitter emitter = new SseEmitter(DEFAULT_TIMEOUT);

        orderEmitters.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> {
            log.debug("SSE order tracking completed: orderId={}", orderId);
            removeEmitter(orderId, emitter);
        });
        emitter.onTimeout(() -> {
            log.warn("SSE order tracking timed out: orderId={}", orderId);
            removeEmitter(orderId, emitter);
        });
        emitter.onError(e -> {
            log.error("SSE order tracking stream error: orderId={}", orderId, e);
            removeEmitter(orderId, emitter);
        });

        try {
            // Send initial connection event
            emitter.send(SseEmitter.event()
                    .name("CONNECTED")
                    .data(Map.of(
                            "orderId", orderId.toString(),
                            "message", "Live tracking connected",
                            "timestamp", Instant.now().toString()
                    )));
        } catch (IOException e) {
            log.warn("Failed to send initial SSE CONNECTED event: orderId={}", orderId, e);
            removeEmitter(orderId, emitter);
        }

        return emitter;
    }

    public void emitStatusUpdate(UUID orderId, OrderStatus status, String message) {
        List<SseEmitter> emitters = orderEmitters.get(orderId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }

        Map<String, String> data = Map.of(
                "orderId", orderId.toString(),
                "status", status.name(),
                "message", message != null ? message : "",
                "timestamp", Instant.now().toString()
        );

        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name("ORDER_STATUS_CHANGED")
                        .data(data));
            } catch (Exception e) {
                log.debug("Failed to send SSE to emitter for order {}: {}", orderId, e.getMessage());
                removeEmitter(orderId, emitter);
            }
        }
    }

    private void removeEmitter(UUID orderId, SseEmitter emitter) {
        List<SseEmitter> list = orderEmitters.get(orderId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                orderEmitters.remove(orderId);
            }
        }
    }
}
