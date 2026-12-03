package com.ecommerce.order.consumer;

import com.ecommerce.events.RefundCompletedEvent;
import com.ecommerce.events.RefundFailedEvent;
import com.ecommerce.order.domain.ProcessedEventEntity;
import com.ecommerce.order.repository.ProcessedEventRepository;
import com.ecommerce.order.service.OrderSagaOrchestrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderSagaEventListenerTest {

    @Mock
    private OrderSagaOrchestrator sagaOrchestrator;
    @Mock
    private ProcessedEventRepository processedEventRepository;
    @Mock
    private Acknowledgment acknowledgment;

    private ObjectMapper objectMapper;
    private OrderSagaEventListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        listener = new OrderSagaEventListener(sagaOrchestrator, processedEventRepository, objectMapper);
    }

    @Test
    @DisplayName("RefundCompleted event delegates to orchestrator, persists processed_events marker, and acknowledges")
    void handlesRefundCompletedEvent() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID fulfillmentId = UUID.randomUUID();
        RefundCompletedEvent event = new RefundCompletedEvent(
                eventId,
                "RefundCompleted",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                UUID.randomUUID(),
                orderId,
                fulfillmentId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "re_test_1",
                new BigDecimal("49.99"),
                "USD",
                "Out of stock"
        );
        String json = objectMapper.writeValueAsString(event);
        when(processedEventRepository.existsByEventId(eventId.toString())).thenReturn(false);

        listener.onSagaEvent(json, acknowledgment);

        verify(sagaOrchestrator).onRefundCompleted(event);
        ArgumentCaptor<ProcessedEventEntity> captor = ArgumentCaptor.forClass(ProcessedEventEntity.class);
        verify(processedEventRepository).save(captor.capture());
        assertEquals(eventId.toString(), captor.getValue().getEventId());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("RefundFailed event delegates to orchestrator, persists processed_events marker, and acknowledges")
    void handlesRefundFailedEvent() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        RefundFailedEvent event = new RefundFailedEvent(
                eventId,
                "RefundFailed",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("49.99"),
                "Provider declined refund"
        );
        String json = objectMapper.writeValueAsString(event);
        when(processedEventRepository.existsByEventId(eventId.toString())).thenReturn(false);

        listener.onSagaEvent(json, acknowledgment);

        verify(sagaOrchestrator).onRefundFailed(event);
        verify(processedEventRepository).save(any(ProcessedEventEntity.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Duplicate eventId is skipped idempotently without calling orchestrator or saving duplicate marker")
    void skipsDuplicateEventIdempotently() {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        RefundCompletedEvent event = new RefundCompletedEvent(
                eventId,
                "RefundCompleted",
                1,
                Instant.now(),
                "payment",
                orderId.toString(),
                orderId,
                null,
                orderId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "re_test_dup",
                new BigDecimal("20.00"),
                "USD",
                "Dup"
        );
        String json = objectMapper.writeValueAsString(event);
        when(processedEventRepository.existsByEventId(eventId.toString())).thenReturn(true);

        listener.onSagaEvent(json, acknowledgment);

        verifyNoInteractions(sagaOrchestrator);
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }
}
