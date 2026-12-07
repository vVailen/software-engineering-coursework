package com.example.reviewclassifier.domain.model;

import java.time.Instant;
import java.util.UUID;

public record OutboxMessage(
        UUID id,
        QualityNotification notification,
        int attempts,
        Instant createdAt
) {
}
