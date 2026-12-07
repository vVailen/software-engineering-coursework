package com.example.reviewclassifier.infrastructure.scheduling;

import com.example.reviewclassifier.domain.model.OutboxMessage;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.port.QualityDeliveryPort;
import com.example.reviewclassifier.domain.port.QualityOutboxPort;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxDispatcherTest {
    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    @Mock
    private QualityOutboxPort outbox;
    @Mock
    private QualityDeliveryPort delivery;

    private ReviewProperties properties;
    private OutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        properties = new ReviewProperties();
        properties.getQuality().setBatchSize(7);
        properties.getQuality().setMaxAttempts(10);
        properties.getQuality().setSlaMinutes(15);
        dispatcher = new OutboxDispatcher(
                outbox,
                delivery,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void doesNotClaimEventsWhenQualityServiceIsNotConfigured() {
        when(delivery.isConfigured()).thenReturn(false);

        dispatcher.dispatchPendingEvents();

        verifyNoInteractions(outbox);
        verify(delivery, never()).deliver(any());
    }

    @Test
    void successfulDeliveryMarksMessageAsDelivered() {
        OutboxMessage message = message(0, NOW.minusSeconds(30));
        when(delivery.isConfigured()).thenReturn(true);
        when(outbox.claimBatch(7)).thenReturn(List.of(message));

        dispatcher.dispatchPendingEvents();

        verify(delivery).deliver(message.notification());
        verify(outbox).markDelivered(message.id(), NOW);
        verify(outbox, never()).scheduleRetry(any(), anyString(), any(), anyBoolean());
    }

    @Test
    void failedDeliverySchedulesRetryWithExponentialBackoff() {
        OutboxMessage message = message(2, NOW.minusSeconds(30));
        when(delivery.isConfigured()).thenReturn(true);
        when(outbox.claimBatch(7)).thenReturn(List.of(message));
        doThrow(new IllegalStateException("remote down"))
                .when(delivery).deliver(message.notification());

        dispatcher.dispatchPendingEvents();

        verify(outbox).scheduleRetry(
                message.id(),
                "IllegalStateException: remote down",
                NOW.plusSeconds(4),
                false
        );
        verify(outbox, never()).markDelivered(any(), any());
    }

    @Test
    void failedDeliveryAtMaximumAttemptsMovesMessageToDeadLetterState() {
        OutboxMessage message = message(10, NOW.minusSeconds(30));
        when(delivery.isConfigured()).thenReturn(true);
        when(outbox.claimBatch(7)).thenReturn(List.of(message));
        doThrow(new IllegalArgumentException("invalid destination"))
                .when(delivery).deliver(message.notification());

        dispatcher.dispatchPendingEvents();

        verify(outbox).scheduleRetry(
                message.id(),
                "IllegalArgumentException: invalid destination",
                NOW.plusSeconds(60),
                true
        );
    }

    private static OutboxMessage message(int attempts, Instant createdAt) {
        QualityNotification notification = new QualityNotification(
                "review-" + attempts,
                1,
                "Товар с браком",
                "negative",
                "test-model",
                createdAt
        );
        return new OutboxMessage(UUID.randomUUID(), notification, attempts, createdAt);
    }
}
