package com.example.reviewclassifier.integration;

import com.example.reviewclassifier.adapters.outbound.persistence.JdbcQualityOutboxAdapter;
import com.example.reviewclassifier.domain.model.OutboxMessage;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:qualityoutbox;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
class JdbcQualityOutboxAdapterIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    @Autowired
    private JdbcQualityOutboxAdapter outbox;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM review_outbox");
        jdbc.update("DELETE FROM review_records");
    }

    @Test
    void claimBatchReturnsOldestEligibleMessagesAndIncrementsAttempts() throws Exception {
        UUID oldestId = insertPending("oldest", NOW.minusSeconds(120), NOW.minusSeconds(120));
        insertPending("newer", NOW.minusSeconds(60), NOW.minusSeconds(60));
        insertPending("future", NOW.plusSeconds(3600), NOW.minusSeconds(30));

        List<OutboxMessage> claimed = outbox.claimBatch(1);

        assertEquals(1, claimed.size());
        assertEquals(oldestId, claimed.get(0).id());
        assertEquals("oldest", claimed.get(0).notification().reviewId());
        assertEquals(1, claimed.get(0).attempts());
        assertEquals("IN_PROGRESS", status(oldestId));
        assertEquals(0, attempts("newer"));
        assertEquals("PENDING", statusByReviewId("future"));
    }

    @Test
    void markDeliveredStoresTimestampAndClearsPreviousError() throws Exception {
        UUID id = insertPending("delivered", NOW.minusSeconds(60), NOW.minusSeconds(60));
        jdbc.update("UPDATE review_outbox SET last_error = ? WHERE id = ?", "previous failure", id.toString());

        outbox.markDelivered(id, NOW);

        assertEquals("DELIVERED", status(id));
        Instant deliveredAt = jdbc.queryForObject(
                "SELECT delivered_at FROM review_outbox WHERE id = ?",
                (rs, rowNum) -> rs.getTimestamp(1).toInstant(),
                id.toString()
        );
        assertEquals(NOW, deliveredAt);
        assertNull(jdbc.queryForObject(
                "SELECT last_error FROM review_outbox WHERE id = ?",
                String.class,
                id.toString()
        ));
    }

    @Test
    void scheduleRetryReturnsMessageToPendingAndSanitizesError() throws Exception {
        UUID id = insertPending("retry", NOW.minusSeconds(60), NOW.minusSeconds(60));
        Instant retryAt = NOW.plusSeconds(8);

        outbox.scheduleRetry(id, "RemoteException: line 1\nline 2", retryAt, false);

        assertEquals("PENDING", status(id));
        assertEquals(retryAt, nextAttemptAt(id));
        assertEquals("RemoteException: line 1 line 2", lastError(id));
    }

    @Test
    void terminalRetryMovesMessageToDeadLetterStateAndTruncatesError() throws Exception {
        UUID id = insertPending("dead", NOW.minusSeconds(60), NOW.minusSeconds(60));
        String longError = "x".repeat(1200);

        outbox.scheduleRetry(id, longError, NOW.plusSeconds(60), true);

        assertEquals("DEAD", status(id));
        assertEquals(900, lastError(id).length());
    }

    private UUID insertPending(String reviewId, Instant nextAttemptAt, Instant createdAt) throws Exception {
        UUID id = UUID.randomUUID();
        QualityNotification notification = new QualityNotification(
                reviewId, 1, "Товар с браком", "negative", "test-model", createdAt);
        jdbc.update("""
                INSERT INTO review_outbox
                (id, review_id, payload, status, attempts, next_attempt_at, created_at)
                VALUES (?, ?, ?, 'PENDING', 0, ?, ?)
                """,
                id.toString(),
                reviewId,
                objectMapper.writeValueAsString(notification),
                Timestamp.from(nextAttemptAt),
                Timestamp.from(createdAt)
        );
        return id;
    }

    private String status(UUID id) {
        return jdbc.queryForObject("SELECT status FROM review_outbox WHERE id = ?", String.class, id.toString());
    }

    private String statusByReviewId(String reviewId) {
        return jdbc.queryForObject(
                "SELECT status FROM review_outbox WHERE review_id = ?", String.class, reviewId);
    }

    private int attempts(String reviewId) {
        Integer value = jdbc.queryForObject(
                "SELECT attempts FROM review_outbox WHERE review_id = ?", Integer.class, reviewId);
        return value == null ? 0 : value;
    }

    private Instant nextAttemptAt(UUID id) {
        return jdbc.queryForObject(
                "SELECT next_attempt_at FROM review_outbox WHERE id = ?",
                (rs, rowNum) -> rs.getTimestamp(1).toInstant(),
                id.toString()
        );
    }

    private String lastError(UUID id) {
        return jdbc.queryForObject(
                "SELECT last_error FROM review_outbox WHERE id = ?", String.class, id.toString());
    }
}
