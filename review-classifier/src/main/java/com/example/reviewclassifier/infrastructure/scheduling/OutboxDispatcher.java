package com.example.reviewclassifier.infrastructure.scheduling;

import com.example.reviewclassifier.domain.model.OutboxMessage;
import com.example.reviewclassifier.domain.port.QualityDeliveryPort;
import com.example.reviewclassifier.domain.port.QualityOutboxPort;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class OutboxDispatcher {
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final QualityOutboxPort outbox;
    private final QualityDeliveryPort delivery;
    private final ReviewProperties properties;
    private final Clock clock;

    public OutboxDispatcher(
            QualityOutboxPort outbox,
            QualityDeliveryPort delivery,
            ReviewProperties properties,
            Clock clock
    ) {
        this.outbox = outbox;
        this.delivery = delivery;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${review.quality.dispatch-interval-ms:2000}")
    public void dispatchPendingEvents() {
        // Keep events durably queued until the destination URL is configured.
        if (!delivery.isConfigured()) {
            return;
        }

        List<OutboxMessage> messages = outbox.claimBatch(properties.getQuality().getBatchSize());
        for (OutboxMessage message : messages) {
            Instant now = Instant.now(clock);
            long ageMinutes = Duration.between(message.createdAt(), now).toMinutes();
            if (ageMinutes >= properties.getQuality().getSlaMinutes()) {
                log.error("quality_delivery_sla_breached reviewId={} ageMinutes={}",
                        message.notification().reviewId(), ageMinutes);
            }

            try {
                delivery.deliver(message.notification());
                outbox.markDelivered(message.id(), Instant.now(clock));
                log.info("quality_notification_delivered reviewId={}",
                        message.notification().reviewId());
            } catch (Exception exception) {
                boolean terminal = message.attempts() >= properties.getQuality().getMaxAttempts();
                long backoffSeconds = Math.min(1L << Math.min(message.attempts(), 6), 60L);
                Instant retryAt = Instant.now(clock).plusSeconds(backoffSeconds);
                outbox.scheduleRetry(
                        message.id(),
                        exception.getClass().getSimpleName() + ": " + exception.getMessage(),
                        retryAt,
                        terminal
                );
                if (terminal) {
                    log.error("quality_notification_dead_letter reviewId={} attempts={}",
                            message.notification().reviewId(), message.attempts());
                } else {
                    log.warn("quality_notification_retry_scheduled reviewId={} attempt={} retryAt={}",
                            message.notification().reviewId(), message.attempts(), retryAt);
                }
            }
        }
    }
}
