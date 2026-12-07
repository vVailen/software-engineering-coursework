package com.example.reviewclassifier.integration;

import com.example.reviewclassifier.adapters.outbound.persistence.JdbcReviewRepositoryAdapter;
import com.example.reviewclassifier.domain.exception.DuplicateReviewException;
import com.example.reviewclassifier.domain.model.ClassificationResult;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.model.QualityNotificationStatus;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.StoredReview;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reviewrepository;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
class JdbcReviewRepositoryAdapterIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    @Autowired
    private JdbcReviewRepositoryAdapter repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM review_outbox");
        jdbc.update("DELETE FROM review_records");
    }

    @Test
    void savesClassificationAndCriticalNotificationAtomically() {
        StoredReview stored = storedReview("repo-critical", true);
        QualityNotification notification = notification("repo-critical");

        repository.save(stored, Optional.of(notification));

        StoredReview loaded = repository.findById("repo-critical").orElseThrow();
        assertEquals(stored, loaded);
        assertEquals(1, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", "repo-critical"));

        String payload = jdbc.queryForObject(
                "SELECT payload FROM review_outbox WHERE review_id = ?",
                String.class,
                "repo-critical"
        );
        assertNotNull(payload);
        assertTrue(payload.contains("repo-critical"));
        assertTrue(payload.contains("Товар с браком"));
    }

    @Test
    void savesNonCriticalClassificationWithoutCreatingOutboxMessage() {
        repository.save(storedReview("repo-normal", false), Optional.empty());

        assertTrue(repository.findById("repo-normal").isPresent());
        assertEquals(0, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", "repo-normal"));
    }

    @Test
    void duplicateReviewIdIsReportedAsDuplicateReviewException() {
        StoredReview stored = storedReview("repo-duplicate", false);
        repository.save(stored, Optional.empty());

        assertThrows(
                DuplicateReviewException.class,
                () -> repository.save(stored, Optional.empty())
        );

        assertEquals(1, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?", "repo-duplicate"));
    }

    @Test
    void outboxInsertFailureRollsBackReviewRecordInsert() {
        String reviewId = "repo-atomic";
        jdbc.update("""
                INSERT INTO review_outbox
                (id, review_id, payload, status, attempts, next_attempt_at, created_at)
                VALUES (?, ?, ?, 'PENDING', 0, ?, ?)
                """,
                UUID.randomUUID().toString(),
                reviewId,
                "{}",
                Timestamp.from(NOW),
                Timestamp.from(NOW)
        );

        assertThrows(
                DuplicateReviewException.class,
                () -> repository.save(
                        storedReview(reviewId, true),
                        Optional.of(notification(reviewId))
                )
        );

        assertEquals(0, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?", reviewId));
        assertEquals(1, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", reviewId));
    }

    private int count(String sql, String reviewId) {
        Integer result = jdbc.queryForObject(sql, Integer.class, reviewId);
        return result == null ? 0 : result;
    }

    private static StoredReview storedReview(String reviewId, boolean critical) {
        ClassificationResult result = new ClassificationResult(
                reviewId,
                Sentiment.NEGATIVE,
                -2.5,
                critical,
                critical ? "LOW_RATING" : "NONE",
                critical ? QualityNotificationStatus.QUEUED : QualityNotificationStatus.NOT_REQUIRED,
                "test-model",
                NOW
        );
        return new StoredReview("a".repeat(64), result);
    }

    private static QualityNotification notification(String reviewId) {
        return new QualityNotification(reviewId, 1, "Товар с браком", "negative", "test-model", NOW);
    }
}
