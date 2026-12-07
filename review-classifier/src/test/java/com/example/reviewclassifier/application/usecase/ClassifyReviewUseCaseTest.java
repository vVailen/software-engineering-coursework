package com.example.reviewclassifier.application.usecase;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reviewclassifier.domain.model.ClassificationResult;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.model.Review;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.domain.model.StoredReview;
import com.example.reviewclassifier.domain.port.ReviewRepositoryPort;
import com.example.reviewclassifier.domain.port.SentimentModelPort;
import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassifyReviewUseCaseTest {
    private static final String FLAGGED_EVENT = "review_text_has_no_letters";

    /** Minimal in-memory port: enough to exercise the use case without Spring. */
    private static final class InMemoryRepository implements ReviewRepositoryPort {
        private final Map<String, StoredReview> records = new HashMap<>();

        @Override
        public Optional<StoredReview> findById(String reviewId) {
            return Optional.ofNullable(records.get(reviewId));
        }

        @Override
        public void save(StoredReview review, Optional<QualityNotification> notification) {
            records.put(review.result().reviewId(), review);
        }
    }

    private final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    private final Logger useCaseLogger = (Logger) LoggerFactory.getLogger(ClassifyReviewUseCase.class);

    @BeforeEach
    void captureLogs() {
        logEvents.start();
        useCaseLogger.addAppender(logEvents);
    }

    @AfterEach
    void releaseLogs() {
        useCaseLogger.detachAppender(logEvents);
        logEvents.stop();
    }

    private ClassifyReviewUseCase useCase(SentimentModelPort model) {
        Clock clock = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
        return new ClassifyReviewUseCase(
                model,
                new CriticalReviewPolicy(2),
                new InMemoryRepository(),
                (result, durationMs) -> { },
                (critical, durationMs) -> { },
                clock
        );
    }

    private List<String> flaggedReviewIds() {
        List<String> ids = new ArrayList<>();
        for (ILoggingEvent event : logEvents.list) {
            if (FLAGGED_EVENT.equals(event.getMessage())
                    || (event.getMessage() != null && event.getMessage().startsWith(FLAGGED_EVENT))) {
                assertEquals(Level.WARN, event.getLevel());
                ids.add(String.valueOf(event.getArgumentArray()[0]));
            }
        }
        return ids;
    }

    @Test
    void textWithoutLettersIsFlaggedButSentimentStillComesFromTheModel() {
        SentimentModelPort model = text -> new SentimentPrediction(Sentiment.NEGATIVE, 0.0, "test-model");
        ClassifyReviewUseCase useCase = useCase(model);

        ClassificationResult result = useCase.execute(new Review("review-mangled", 1, "????? ?????? ? ??????"));

        assertEquals(Sentiment.NEGATIVE, result.sentiment());
        assertEquals(0.0, result.score(), 1e-9);
        assertTrue(result.critical());
        assertEquals(List.of("review-mangled"), flaggedReviewIds());
    }

    @Test
    void normalTextIsNotFlagged() {
        SentimentModelPort model = text -> new SentimentPrediction(Sentiment.POSITIVE, 4.0, "test-model");

        ClassificationResult result = useCase(model).execute(new Review("review-ok", 5, "Хороший товар"));

        assertEquals(Sentiment.POSITIVE, result.sentiment());
        assertEquals(4.0, result.score(), 1e-9);
        assertFalse(result.critical());
        assertTrue(flaggedReviewIds().isEmpty());
    }

    @Test
    void ratingDoesNotAffectSentimentOnlyCriticality() {
        SentimentModelPort negativeModel = text -> new SentimentPrediction(Sentiment.NEGATIVE, -4.5, "test-model");
        ClassifyReviewUseCase useCase = useCase(negativeModel);

        ClassificationResult lowRating = useCase.execute(new Review("review-low", 1, "Брак"));
        ClassificationResult highRating = useCase.execute(new Review("review-high", 5, "Брак"));

        assertEquals(Sentiment.NEGATIVE, lowRating.sentiment());
        assertEquals(Sentiment.NEGATIVE, highRating.sentiment());
        assertTrue(lowRating.critical());
        assertFalse(highRating.critical());
        assertTrue(flaggedReviewIds().isEmpty());
    }
}
