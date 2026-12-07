package com.example.reviewclassifier.adapters.outbound.persistence;

import com.example.reviewclassifier.domain.exception.DuplicateReviewException;
import com.example.reviewclassifier.domain.model.*;
import com.example.reviewclassifier.domain.port.ReviewRepositoryPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcReviewRepositoryAdapter implements ReviewRepositoryPort {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public JdbcReviewRepositoryAdapter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    private final RowMapper<StoredReview> rowMapper = (rs, rowNum) -> {
        ClassificationResult result = new ClassificationResult(
                rs.getString("review_id"),
                Sentiment.valueOf(rs.getString("sentiment")),
                rs.getDouble("score"),
                rs.getBoolean("critical"),
                rs.getString("critical_reason"),
                QualityNotificationStatus.valueOf(rs.getString("notification_status")),
                rs.getString("model_version"),
                rs.getTimestamp("processed_at").toInstant()
        );
        return new StoredReview(rs.getString("request_hash"), result);
    };

    @Override
    public Optional<StoredReview> findById(String reviewId) {
        return jdbc.query("SELECT * FROM review_records WHERE review_id = ?",
                        rowMapper, reviewId)
                .stream()
                .findFirst();
    }

    @Override
    @Transactional
    public void save(StoredReview review, Optional<QualityNotification> notification) {
        ClassificationResult result = review.result();
        try {
            jdbc.update("""
                    INSERT INTO review_records
                    (review_id, request_hash, sentiment, score, critical, critical_reason,
                     notification_status, model_version, processed_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    result.reviewId(),
                    review.requestHash(),
                    result.sentiment().name(),
                    result.score(),
                    result.critical(),
                    result.criticalReason(),
                    result.qualityNotificationStatus().name(),
                    result.modelVersion(),
                    Timestamp.from(result.processedAt())
            );

            if (notification.isPresent()) {
                QualityNotification event = notification.get();
                String payload = objectMapper.writeValueAsString(event);
                jdbc.update("""
                        INSERT INTO review_outbox
                        (id, review_id, payload, status, attempts, next_attempt_at, created_at)
                        VALUES (?, ?, ?, 'PENDING', 0, ?, ?)
                        """,
                        UUID.randomUUID().toString(),
                        event.reviewId(),
                        payload,
                        Timestamp.from(result.processedAt()),
                        Timestamp.from(event.receivedAt())
                );
            }
        } catch (DuplicateKeyException exception) {
            throw new DuplicateReviewException("Review ID already exists", exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize quality notification", exception);
        }
    }
}
