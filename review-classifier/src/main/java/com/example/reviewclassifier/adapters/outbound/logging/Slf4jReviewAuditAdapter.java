package com.example.reviewclassifier.adapters.outbound.logging;

import com.example.reviewclassifier.domain.model.ClassificationResult;
import com.example.reviewclassifier.domain.port.ReviewAuditPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class Slf4jReviewAuditAdapter implements ReviewAuditPort {
    private static final Logger log = LoggerFactory.getLogger(Slf4jReviewAuditAdapter.class);

    @Override
    public void recordClassification(ClassificationResult result, long durationMs) {
        // Intentionally do not log review text, names, phone numbers, or the full request body.
        log.info(
                "review_classified reviewId={} sentiment={} critical={} modelVersion={} durationMs={}",
                result.reviewId(),
                result.sentiment().name().toLowerCase(),
                result.critical(),
                result.modelVersion(),
                durationMs
        );
    }
}
