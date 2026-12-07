package com.example.reviewclassifier.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reviewtest;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
@AutoConfigureMockMvc
class ReviewControllerIntegrationTest {
    private static final String CLASSIFY_PATH = "/api/v1/reviews/classify";

    @Autowired
    private MockMvc mockMvc;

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
    void criticalReviewReturns202AndIsStoredInReviewTableAndOutbox() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewId": "review-critical-1",
                                  "rating": 1,
                                  "text": "Товар пришёл с браком и сломался"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.reviewId").value("review-critical-1"))
                .andExpect(jsonPath("$.critical").value(true))
                .andExpect(jsonPath("$.criticalReason").value("LOW_RATING"))
                .andExpect(jsonPath("$.sentiment").value("negative"))
                .andExpect(jsonPath("$.qualityNotificationStatus").value("QUEUED"))
                .andExpect(jsonPath("$.modelVersion").value("sentiment_v1-demo"))
                .andExpect(jsonPath("$.processedAt").isNotEmpty());

        assertEquals(1, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?", "review-critical-1"));
        assertEquals(1, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", "review-critical-1"));
    }

    @Test
    void nonCriticalReviewReturns200AndDoesNotCreateOutboxMessage() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewId": "review-normal-1",
                                  "rating": 5,
                                  "text": "Хороший товар, отличное качество"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.critical").value(false))
                .andExpect(jsonPath("$.criticalReason").value("NONE"))
                .andExpect(jsonPath("$.sentiment").value("positive"))
                .andExpect(jsonPath("$.qualityNotificationStatus").value("NOT_REQUIRED"));

        assertEquals(1, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?", "review-normal-1"));
        assertEquals(0, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", "review-normal-1"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6, -1, 10})
    void ratingOutsideOneToFiveReturns400(int rating) throws Exception {
        String body = objectMapper.createObjectNode()
                .put("reviewId", "review-invalid-rating-" + rating)
                .put("rating", rating)
                .put("text", "Текст отзыва")
                .toString();

        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertEquals(0, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?",
                "review-invalid-rating-" + rating));
    }

    @Test
    void missingRatingReturns400() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewId": "review-no-rating",
                                  "text": "Текст отзыва"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void blankReviewIdReturns400() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"   ","rating":3,"text":"Текст отзыва"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void blankTextReturns400() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"review-blank-text","rating":3,"text":"   "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void textLongerThanFiveThousandCharactersReturns400() throws Exception {
        String body = objectMapper.createObjectNode()
                .put("reviewId", "review-too-long")
                .put("rating", 3)
                .put("text", "я".repeat(5001))
                .toString();

        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void malformedJsonReturns400WithInvalidJsonCode() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_JSON"));
    }

    @Test
    void sameReviewIdAndSamePayloadAreIdempotent() throws Exception {
        String body = """
                {
                  "reviewId": "review-idempotent-1",
                  "rating": 1,
                  "text": "Брак"
                }
                """;

        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());

        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());

        assertEquals(1, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?",
                "review-idempotent-1"));
        assertEquals(1, count("SELECT COUNT(*) FROM review_outbox WHERE review_id = ?",
                "review-idempotent-1"));
    }

    @Test
    void sameReviewIdWithDifferentPayloadReturns409() throws Exception {
        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"review-conflict-1","rating":1,"text":"Брак"}
                                """))
                .andExpect(status().isAccepted());

        mockMvc.perform(post(CLASSIFY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"review-conflict-1","rating":5,"text":"Хороший товар"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        assertEquals(1, count("SELECT COUNT(*) FROM review_records WHERE review_id = ?",
                "review-conflict-1"));
    }

    private int count(String sql, String reviewId) {
        Integer result = jdbc.queryForObject(sql, Integer.class, reviewId);
        return result == null ? 0 : result;
    }
}
