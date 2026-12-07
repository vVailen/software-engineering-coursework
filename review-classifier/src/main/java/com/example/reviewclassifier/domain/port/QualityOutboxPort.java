package com.example.reviewclassifier.domain.port;

import com.example.reviewclassifier.domain.model.OutboxMessage;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface QualityOutboxPort {
    List<OutboxMessage> claimBatch(int limit);
    void markDelivered(UUID id, Instant deliveredAt);
    void scheduleRetry(UUID id, String error, Instant nextAttemptAt, boolean terminal);
}
