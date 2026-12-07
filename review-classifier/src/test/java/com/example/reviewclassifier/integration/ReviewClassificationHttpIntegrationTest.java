package com.example.reviewclassifier.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end classification checks over a real HTTP connection: JSON bytes on the wire ->
 * servlet container -> Jackson -> controller -> use case -> demo model -> JSON response.
 *
 * <p>Request bodies are sent as explicit UTF-8 bytes because that is the encoding of the
 * API contract. A client that sends Cyrillic in a single-byte encoding turns the text into
 * "?????" on the wire; such a text contains no vocabulary word and is legitimately scored
 * as 0.0, which is why the wire encoding is pinned here together with the scores.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:reviewhttp;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
class ReviewClassificationHttpIntegrationTest {
    private static final String CLASSIFY_PATH = "/api/v1/reviews/classify";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private record Reply(int status, JsonNode json) {
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM review_outbox");
        jdbc.update("DELETE FROM review_records");
    }

    private Reply post(byte[] body, String contentType) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + CLASSIFY_PATH))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        HttpResponse<String> response = httpClient.send(
                request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Reply(response.statusCode(), objectMapper.readTree(response.body()));
    }

    private Reply postUtf8(String json) throws Exception {
        return post(json.getBytes(StandardCharsets.UTF_8), "application/json");
    }

    private Reply postJson(int rating, String text) throws Exception {
        String body = objectMapper.createObjectNode()
                .put("reviewId", "http-review")
                .put("rating", rating)
                .put("text", text)
                .toString();
        return postUtf8(body);
    }

    private static void assertScore(Reply reply, double expectedScore, String expectedSentiment) {
        assertEquals(expectedScore, reply.json().path("score").asDouble(), 1e-9);
        assertEquals(expectedSentiment, reply.json().path("sentiment").asText());
    }

    private int outboxCount(String reviewId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM review_outbox WHERE review_id = ?", Integer.class, reviewId);
        return count == null ? 0 : count;
    }

    /** The exact negative request from the task description: браком (-2.5) + сломался (-2.0) = -4.5. */
    @Test
    void negativeReviewReturns202WithScoreMinusFourPointFive() throws Exception {
        Reply reply = postUtf8("""
                {
                  "reviewId": "review-001",
                  "rating": 1,
                  "text": "Товар пришёл с браком и сломался через день"
                }
                """);

        assertEquals(202, reply.status());
        assertScore(reply, -4.5, "negative");
        assertEquals("review-001", reply.json().path("reviewId").asText());
        assertTrue(reply.json().path("critical").asBoolean());
        assertEquals("LOW_RATING", reply.json().path("criticalReason").asText());
        assertEquals("QUEUED", reply.json().path("qualityNotificationStatus").asText());
        assertEquals("sentiment_v1-demo", reply.json().path("modelVersion").asText());
        assertEquals(1, outboxCount("review-001"));
    }

    /** The exact positive request from the task description: отличный (2.0) + понравился (1.8) + рекомендую (1.5) = 5.3. */
    @Test
    void positiveReviewReturns200WithScoreFivePointThree() throws Exception {
        Reply reply = postUtf8("""
                {
                  "reviewId": "review-002",
                  "rating": 5,
                  "text": "Отличный товар, очень понравился, рекомендую"
                }
                """);

        assertEquals(200, reply.status());
        assertScore(reply, 5.3, "positive");
        assertEquals("review-002", reply.json().path("reviewId").asText());
        assertFalse(reply.json().path("critical").asBoolean());
        assertEquals("NONE", reply.json().path("criticalReason").asText());
        assertEquals("NOT_REQUIRED", reply.json().path("qualityNotificationStatus").asText());
        assertEquals("sentiment_v1-demo", reply.json().path("modelVersion").asText());
        assertEquals(0, outboxCount("review-002"));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" -> score {1}, {2}")
    @CsvSource(value = {
            "хороший                              |  2.0 | positive",
            "отличный                             |  2.0 | positive",
            "браком                               | -2.5 | negative",
            "сломался                             | -2.0 | negative",
            "браком сломался                      | -4.5 | negative",
            "отличный товар понравился рекомендую |  5.3 | positive"
    }, delimiterString = "|")
    void vocabularyWordsAreScoredOverHttp(String text, double expectedScore, String expectedSentiment) throws Exception {
        Reply reply = postJson(3, text);

        assertEquals(200, reply.status());
        assertScore(reply, expectedScore, expectedSentiment);
    }

    @Test
    void upperCaseTextIsClassifiedOverHttp() throws Exception {
        Reply reply = postJson(4, "ХОРОШИЙ ОТЛИЧНЫЙ ТОВАР");

        assertEquals(200, reply.status());
        assertScore(reply, 4.0, "positive");
    }

    @Test
    void punctuationIsIgnoredOverHttp() throws Exception {
        Reply reply = postJson(5, "Отличный!!! товар, понравился... рекомендую?!");

        assertEquals(200, reply.status());
        assertScore(reply, 5.3, "positive");
    }

    @Test
    void textWithoutKnownWordsScoresZeroOverHttp() throws Exception {
        Reply reply = postJson(3, "Нейтральный текст без словарных слов");

        assertEquals(200, reply.status());
        assertScore(reply, 0.0, "negative");
    }

    @Test
    void blankTextReturns400() throws Exception {
        Reply reply = postJson(3, "   ");

        assertEquals(400, reply.status());
        assertEquals("VALIDATION_ERROR", reply.json().path("code").asText());
    }

    /** The API contract is UTF-8 JSON: a body in a single-byte encoding is rejected instead of being mis-decoded. */
    @Test
    void nonUtf8JsonBodyIsRejectedWith400() throws Exception {
        byte[] windows1251Body = """
                {"reviewId":"http-cp1251","rating":1,"text":"Товар пришёл с браком"}"""
                .getBytes(Charset.forName("windows-1251"));

        Reply reply = post(windows1251Body, "application/json");

        assertEquals(400, reply.status());
        assertEquals("INVALID_JSON", reply.json().path("code").asText());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM review_records WHERE review_id = ?",
                Integer.class, "http-cp1251"));
    }
}
