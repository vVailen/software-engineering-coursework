package com.example.reviewclassifier.adapters.inbound.http;

import com.example.reviewclassifier.domain.model.ClassificationResult;

import java.time.Instant;

public record ReviewResponse(
        String reviewId,
        String sentiment,
        double score,
        boolean critical,
        String criticalReason,
        String qualityNotificationStatus,
        String modelVersion,
        Instant processedAt
) {
    public static ReviewResponse from(ClassificationResult result) {
        return new ReviewResponse(
                result.reviewId(),
                result.sentiment().name().toLowerCase(),
                result.score(),
                result.critical(),
                result.criticalReason(),
                result.qualityNotificationStatus().name(),
                result.modelVersion(),
                result.processedAt()
        );
    }
}
