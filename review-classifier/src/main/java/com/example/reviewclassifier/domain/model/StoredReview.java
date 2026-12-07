package com.example.reviewclassifier.domain.model;

public record StoredReview(String requestHash, ClassificationResult result) {
}
