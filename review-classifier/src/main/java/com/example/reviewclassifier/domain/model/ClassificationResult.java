package com.example.reviewclassifier.domain.model;

import java.time.Instant;

public record ClassificationResult(
        String reviewId,
        Sentiment sentiment,
        double score,
        boolean critical,
        String criticalReason,
        QualityNotificationStatus qualityNotificationStatus,
        String modelVersion,
        Instant processedAt
) {
}
