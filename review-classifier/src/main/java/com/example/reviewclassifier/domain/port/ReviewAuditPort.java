package com.example.reviewclassifier.domain.port;

import com.example.reviewclassifier.domain.model.ClassificationResult;

public interface ReviewAuditPort {
    void recordClassification(ClassificationResult result, long durationMs);
}
