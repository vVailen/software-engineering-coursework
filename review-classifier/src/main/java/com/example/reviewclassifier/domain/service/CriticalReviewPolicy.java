package com.example.reviewclassifier.domain.service;

public class CriticalReviewPolicy {
    private final int maximumCriticalRating;

    public CriticalReviewPolicy(int maximumCriticalRating) {
        if (maximumCriticalRating < 1 || maximumCriticalRating > 5) {
            throw new IllegalArgumentException("maximumCriticalRating must be between 1 and 5");
        }
        this.maximumCriticalRating = maximumCriticalRating;
    }

    public boolean isCritical(int rating) {
        return rating <= maximumCriticalRating;
    }

    public String reasonFor(int rating) {
        return isCritical(rating) ? "LOW_RATING" : "NONE";
    }
}
