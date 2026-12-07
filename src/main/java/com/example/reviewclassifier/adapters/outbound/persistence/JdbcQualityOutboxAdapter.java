package com.example.reviewclassifier.adapters.outbound.persistence;

import com.example.reviewclassifier.domain.model.OutboxMessage;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.port.QualityOutboxPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcQualityOutboxAdapter implements QualityOutboxPort {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public JdbcQualityOutboxAdapter(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public List<OutboxMessage> claimBatch(int limit) {
        List<String> ids = jdbc.query(
                """
                SELECT id FROM review_outbox
                WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY created_at
                LIMIT ?
                """,
                (rs, rowNum) -> rs.getString("id"),
                limit
        );

        List<OutboxMessage> claimed = new ArrayList<>();
        for (String id : ids) {
            int updated = jdbc.update("""
                    UPDATE review_outbox
                    SET status = 'IN_PROGRESS', attempts = attempts + 1
                    WHERE id = ? AND status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
                    """, id);
            if (updated == 1) {
                claimed.add(loadMessage(id));
            }
        }
        return List.copyOf(claimed);
    }

    private OutboxMessage loadMessage(String id) {
        return jdbc.queryForObject(
                "SELECT id, payload, attempts, created_at FROM review_outbox WHERE id = ?",
                (rs, rowNum) -> {
                    try {
                        QualityNotification notification = objectMapper.readValue(
                                rs.getString("payload"), QualityNotification.class);
                        return new OutboxMessage(
                                UUID.fromString(rs.getString("id")),
                                notification,
                                rs.getInt("attempts"),
                                rs.getTimestamp("created_at").toInstant()
                        );
                    } catch (JsonProcessingException exception) {
                        throw new IllegalStateException("Invalid Outbox payload", exception);
                    }
                },
                id
        );
    }

    @Override
    public void markDelivered(UUID id, Instant deliveredAt) {
        jdbc.update("""
                UPDATE review_outbox
                SET status = 'DELIVERED', delivered_at = ?, last_error = NULL
                WHERE id = ?
                """, Timestamp.from(deliveredAt), id.toString());
    }

    @Override
    public void scheduleRetry(UUID id, String error, Instant nextAttemptAt, boolean terminal) {
        String safeError = error == null ? "delivery failed" : error.replaceAll("[\\r\\n]", " ");
        if (safeError.length() > 900) {
            safeError = safeError.substring(0, 900);
        }
        jdbc.update("""
                UPDATE review_outbox
                SET status = ?, next_attempt_at = ?, last_error = ?
                WHERE id = ?
                """,
                terminal ? "DEAD" : "PENDING",
                Timestamp.from(nextAttemptAt),
                safeError,
                id.toString()
        );
    }
}
