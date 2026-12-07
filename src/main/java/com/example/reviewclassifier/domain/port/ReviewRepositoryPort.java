package com.example.reviewclassifier.domain.port;

import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.model.StoredReview;

import java.util.Optional;

public interface ReviewRepositoryPort {
    Optional<StoredReview> findById(String reviewId);

    /**
     * Stores the classification and, when present, the notification event in one DB transaction.
     * Throws DuplicateReviewException if reviewId has already been inserted concurrently.
     */
    void save(StoredReview review, Optional<QualityNotification> notification);
}
