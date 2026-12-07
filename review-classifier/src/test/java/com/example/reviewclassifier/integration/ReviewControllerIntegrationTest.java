package com.example.reviewclassifier.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reviewtest;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
@AutoConfigureMockMvc
class ReviewControllerIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM review_outbox");
        jdbc.update("DELETE FROM review_records");
    }

    @Test
    void criticalReviewReturns202AndIsStoredInOutbox() throws Exception {
        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewId": "review-critical-1",
                                  "rating": 1,
                                  "text": "Товар пришёл с браком и сломался"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.critical").value(true))
                .andExpect(jsonPath("$.sentiment").value("negative"))
                .andExpect(jsonPath("$.qualityNotificationStatus").value("QUEUED"));

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM review_outbox WHERE review_id = ?",
                Integer.class,
                "review-critical-1"
        );
        org.junit.jupiter.api.Assertions.assertEquals(1, count);
    }

    @Test
    void nonCriticalReviewReturns200() throws Exception {
        mockMvc.perform(post("/api/v1/reviews/classify")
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
                .andExpect(jsonPath("$.sentiment").value("positive"))
                .andExpect(jsonPath("$.qualityNotificationStatus").value("NOT_REQUIRED"));
    }

    @Test
    void invalidRatingReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewId": "review-invalid-1",
                                  "rating": 6,
                                  "text": "Текст отзыва"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void missingRatingReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/reviews/classify")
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
    void sameReviewIdAndSamePayloadAreIdempotent() throws Exception {
        String body = """
                {
                  "reviewId": "review-idempotent-1",
                  "rating": 1,
                  "text": "Брак"
                }
                """;

        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM review_records WHERE review_id = ?",
                Integer.class,
                "review-idempotent-1"
        );
        org.junit.jupiter.api.Assertions.assertEquals(1, count);
    }

    @Test
    void sameReviewIdWithDifferentPayloadReturns409() throws Exception {
        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"review-conflict-1","rating":1,"text":"Брак"}
                                """))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/v1/reviews/classify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewId":"review-conflict-1","rating":5,"text":"Хороший товар"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }
}
