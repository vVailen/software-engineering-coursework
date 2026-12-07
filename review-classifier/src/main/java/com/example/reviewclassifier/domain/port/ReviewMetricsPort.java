package com.example.reviewclassifier.domain.port;

public interface ReviewMetricsPort {
    void recordClassification(boolean critical, long durationMs);
}
