package com.example.reviewclassifier.application.usecase;

import com.example.reviewclassifier.domain.exception.DuplicateReviewException;
import com.example.reviewclassifier.domain.exception.ReviewConflictException;
import com.example.reviewclassifier.domain.model.*;
import com.example.reviewclassifier.domain.port.*;
import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class ClassifyReviewUseCase {
    private static final Logger log = LoggerFactory.getLogger(ClassifyReviewUseCase.class);

    private final SentimentModelPort sentimentModel;
    private final CriticalReviewPolicy criticalReviewPolicy;
    private final ReviewRepositoryPort reviewRepository;
    private final ReviewAuditPort audit;
    private final ReviewMetricsPort metrics;
    private final Clock clock;

    public ClassifyReviewUseCase(
            SentimentModelPort sentimentModel,
            CriticalReviewPolicy criticalReviewPolicy,
            ReviewRepositoryPort reviewRepository,
            ReviewAuditPort audit,
            ReviewMetricsPort metrics,
            Clock clock
    ) {
        this.sentimentModel = sentimentModel;
        this.criticalReviewPolicy = criticalReviewPolicy;
        this.reviewRepository = reviewRepository;
        this.audit = audit;
        this.metrics = metrics;
        this.clock = clock;
    }

    public ClassificationResult execute(Review review) {
        String requestHash = fingerprint(review);
        Optional<StoredReview> existing = reviewRepository.findById(review.reviewId());
        if (existing.isPresent()) {
            return returnIfSameRequest(existing.get(), requestHash);
        }

        warnIfTextHasNoLetters(review);

        Instant receivedAt = Instant.now(clock);
        long startedAt = System.nanoTime();
        SentimentPrediction prediction = sentimentModel.predict(review.text());
        boolean critical = criticalReviewPolicy.isCritical(review.rating());
        Instant processedAt = Instant.now(clock);

        ClassificationResult result = new ClassificationResult(
                review.reviewId(),
                prediction.sentiment(),
                prediction.score(),
                critical,
                criticalReviewPolicy.reasonFor(review.rating()),
                critical ? QualityNotificationStatus.QUEUED : QualityNotificationStatus.NOT_REQUIRED,
                prediction.modelVersion(),
                processedAt
        );

        StoredReview stored = new StoredReview(requestHash, result);
        Optional<QualityNotification> notification = critical
                ? Optional.of(new QualityNotification(
                        review.reviewId(),
                        review.rating(),
                        review.text(),
                        prediction.sentiment().name().toLowerCase(),
                        prediction.modelVersion(),
                        receivedAt
                ))
                : Optional.empty();

        try {
            // The repository adapter persists the result and Outbox event atomically.
            reviewRepository.save(stored, notification);
        } catch (DuplicateReviewException race) {
            StoredReview concurrent = reviewRepository.findById(review.reviewId())
                    .orElseThrow(() -> race);
            return returnIfSameRequest(concurrent, requestHash);
        }

        long durationMs = Math.max(0, (System.nanoTime() - startedAt) / 1_000_000);
        audit.recordClassification(result, durationMs);
        metrics.recordClassification(critical, durationMs);
        return result;
    }

    /**
     * A review text without a single letter is almost always a client-side encoding problem:
     * for example, a client that sends the body in a single-byte encoding replaces every
     * Cyrillic letter with "?" before the request reaches the server. The model legitimately
     * scores such a text as 0.0 ("no known words"), so the reason is surfaced in the log
     * instead of staying silent. The text itself is intentionally not logged.
     */
    private void warnIfTextHasNoLetters(Review review) {
        String text = review.text();
        if (text != null && text.codePoints().noneMatch(Character::isLetter)) {
            log.warn("review_text_has_no_letters reviewId={} hint=text has no letters, check request body encoding (UTF-8 JSON is required)",
                    review.reviewId());
        }
    }

    private ClassificationResult returnIfSameRequest(StoredReview existing, String requestHash) {
        if (!existing.requestHash().equals(requestHash)) {
            throw new ReviewConflictException(
                    "reviewId уже зарегистрирован с другим содержимым."
            );
        }
        return existing.result();
    }

    private String fingerprint(Review review) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = (review.rating() + "\n" + review.text()).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
