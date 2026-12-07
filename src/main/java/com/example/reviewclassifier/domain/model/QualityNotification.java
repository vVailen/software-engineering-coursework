package com.example.reviewclassifier.domain.model;

import java.time.Instant;

public record QualityNotification(
        String reviewId,
        int rating,
        String text,
        String sentiment,
        String modelVersion,
        Instant receivedAt
) {
}
