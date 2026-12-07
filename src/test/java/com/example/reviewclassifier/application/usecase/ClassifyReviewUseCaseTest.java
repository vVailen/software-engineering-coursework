package com.example.reviewclassifier.application.usecase;

import com.example.reviewclassifier.domain.exception.DuplicateReviewException;
import com.example.reviewclassifier.domain.exception.ReviewConflictException;
import com.example.reviewclassifier.domain.model.ClassificationResult;
import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.model.QualityNotificationStatus;
import com.example.reviewclassifier.domain.model.Review;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.domain.model.StoredReview;
import com.example.reviewclassifier.domain.port.ReviewAuditPort;
import com.example.reviewclassifier.domain.port.ReviewMetricsPort;
import com.example.reviewclassifier.domain.port.ReviewRepositoryPort;
import com.example.reviewclassifier.domain.port.SentimentModelPort;
import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClassifyReviewUseCaseTest {
    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    @Mock
    private SentimentModelPort sentimentModel;
    @Mock
    private ReviewRepositoryPort reviewRepository;
    @Mock
    private ReviewAuditPort audit;
    @Mock
    private ReviewMetricsPort metrics;

    private ClassifyReviewUseCase useCase;
    private final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    private final Logger useCaseLogger = (Logger) LoggerFactory.getLogger(ClassifyReviewUseCase.class);

    @BeforeEach
    void setUp() {
        logEvents.start();
        useCaseLogger.addAppender(logEvents);
        useCase = new ClassifyReviewUseCase(
                sentimentModel,
                new CriticalReviewPolicy(2),
                reviewRepository,
                audit,
                metrics,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @AfterEach
    void releaseLogs() {
        useCaseLogger.detachAppender(logEvents);
        logEvents.stop();
    }

    @Test
    void criticalReviewIsClassifiedAndSavedWithOutboxNotification() {
        Review review = new Review("critical-1", 1, "Товар пришёл с браком");
        SentimentPrediction prediction = new SentimentPrediction(Sentiment.NEGATIVE, -2.5, "test-model");
        when(reviewRepository.findById(review.reviewId())).thenReturn(Optional.empty());
        when(sentimentModel.predict(review.text())).thenReturn(prediction);

        ClassificationResult result = useCase.execute(review);

        assertEquals(review.reviewId(), result.reviewId());
        assertEquals(Sentiment.NEGATIVE, result.sentiment());
        assertEquals(-2.5, result.score(), 1e-9);
        assertTrue(result.critical());
        assertEquals("LOW_RATING", result.criticalReason());
        assertEquals(QualityNotificationStatus.QUEUED, result.qualityNotificationStatus());
        assertEquals("test-model", result.modelVersion());
        assertEquals(NOW, result.processedAt());

        ArgumentCaptor<StoredReview> storedCaptor = ArgumentCaptor.forClass(StoredReview.class);
        ArgumentCaptor<Optional> notificationCaptor = ArgumentCaptor.forClass(Optional.class);
        verify(reviewRepository).save(storedCaptor.capture(), notificationCaptor.capture());

        StoredReview stored = storedCaptor.getValue();
        assertEquals(result, stored.result());
        assertEquals(64, stored.requestHash().length(), "SHA-256 fingerprint must be hexadecimal");

        Optional<?> capturedNotification = notificationCaptor.getValue();
        QualityNotification notification = (QualityNotification) capturedNotification.orElseThrow();
        assertEquals(review.reviewId(), notification.reviewId());
        assertEquals(review.rating(), notification.rating());
        assertEquals(review.text(), notification.text());
        assertEquals("negative", notification.sentiment());
        assertEquals("test-model", notification.modelVersion());
        assertEquals(NOW, notification.receivedAt());

        verify(audit).recordClassification(eq(result), anyLong());
        verify(metrics).recordClassification(eq(true), anyLong());
    }

    @Test
    void nonCriticalReviewIsSavedWithoutOutboxNotification() {
        Review review = new Review("normal-1", 5, "Отличный товар");
        when(reviewRepository.findById(review.reviewId())).thenReturn(Optional.empty());
        when(sentimentModel.predict(review.text()))
                .thenReturn(new SentimentPrediction(Sentiment.POSITIVE, 2.0, "test-model"));

        ClassificationResult result = useCase.execute(review);

        assertFalse(result.critical());
        assertEquals("NONE", result.criticalReason());
        assertEquals(QualityNotificationStatus.NOT_REQUIRED, result.qualityNotificationStatus());
        verify(reviewRepository).save(any(StoredReview.class), eq(Optional.empty()));
        verify(metrics).recordClassification(eq(false), anyLong());
        verify(audit).recordClassification(eq(result), anyLong());
    }

    @Test
    void sameReviewIdAndSamePayloadReturnPreviouslyStoredResultWithoutReclassification() throws Exception {
        Review review = new Review("duplicate-1", 4, "Хороший товар");
        ClassificationResult cached = result(review.reviewId(), false);
        when(reviewRepository.findById(review.reviewId()))
                .thenReturn(Optional.of(new StoredReview(fingerprint(review), cached)));

        ClassificationResult actual = useCase.execute(review);

        assertSame(cached, actual);
        verifyNoInteractions(sentimentModel, audit, metrics);
        verify(reviewRepository, never()).save(any(), any());
    }

    @Test
    void sameReviewIdWithDifferentPayloadThrowsConflict() {
        Review review = new Review("conflict-1", 5, "Новый текст");
        when(reviewRepository.findById(review.reviewId()))
                .thenReturn(Optional.of(new StoredReview("different-fingerprint", result(review.reviewId(), false))));

        assertThrows(ReviewConflictException.class, () -> useCase.execute(review));

        verifyNoInteractions(sentimentModel, audit, metrics);
        verify(reviewRepository, never()).save(any(), any());
    }

    @Test
    void concurrentDuplicateWithSamePayloadReturnsTheWinningRequest() throws Exception {
        Review review = new Review("race-1", 1, "Брак");
        ClassificationResult winner = result(review.reviewId(), true);
        when(reviewRepository.findById(review.reviewId()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new StoredReview(fingerprint(review), winner)));
        when(sentimentModel.predict(review.text()))
                .thenReturn(new SentimentPrediction(Sentiment.NEGATIVE, -2.5, "test-model"));
        doThrow(new DuplicateReviewException("duplicate", null))
                .when(reviewRepository).save(any(StoredReview.class), any());

        ClassificationResult actual = useCase.execute(review);

        assertSame(winner, actual);
        verify(reviewRepository, times(2)).findById(review.reviewId());
        verifyNoInteractions(audit, metrics);
    }

    @Test
    void concurrentDuplicateWithDifferentPayloadThrowsConflict() throws Exception {
        Review review = new Review("race-conflict-1", 1, "Брак");
        when(reviewRepository.findById(review.reviewId()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new StoredReview("other-fingerprint", result(review.reviewId(), true))));
        when(sentimentModel.predict(review.text()))
                .thenReturn(new SentimentPrediction(Sentiment.NEGATIVE, -2.5, "test-model"));
        doThrow(new DuplicateReviewException("duplicate", null))
                .when(reviewRepository).save(any(StoredReview.class), any());

        assertThrows(ReviewConflictException.class, () -> useCase.execute(review));

        verifyNoInteractions(audit, metrics);
    }

    @Test
    void ratingChangesCriticalityButDoesNotChangeModelSentiment() {
        Review lowRating = new Review("negative-low", 1, "Брак");
        Review highRating = new Review("negative-high", 5, "Брак");
        when(reviewRepository.findById(anyString())).thenReturn(Optional.empty());
        when(sentimentModel.predict("Брак"))
                .thenReturn(new SentimentPrediction(Sentiment.NEGATIVE, -2.5, "test-model"));

        ClassificationResult lowResult = useCase.execute(lowRating);
        ClassificationResult highResult = useCase.execute(highRating);

        assertEquals(Sentiment.NEGATIVE, lowResult.sentiment());
        assertEquals(Sentiment.NEGATIVE, highResult.sentiment());
        assertTrue(lowResult.critical());
        assertFalse(highResult.critical());
    }

    @Test
    void textWithoutLettersIsLoggedAsWarningButStillClassified() {
        Review review = new Review("mangled-text", 1, "????? ?????");
        when(reviewRepository.findById(review.reviewId())).thenReturn(Optional.empty());
        when(sentimentModel.predict(review.text()))
                .thenReturn(new SentimentPrediction(Sentiment.NEGATIVE, 0.0, "test-model"));

        ClassificationResult result = useCase.execute(review);

        assertEquals(Sentiment.NEGATIVE, result.sentiment());
        assertEquals(0.0, result.score(), 1e-9);
        assertTrue(logEvents.list.stream().anyMatch(event ->
                event.getLevel() == Level.WARN
                        && event.getFormattedMessage().contains("review_text_has_no_letters")
                        && event.getFormattedMessage().contains("mangled-text")));
    }

    @Test
    void modelFailureIsPropagatedAndNothingIsPersisted() {
        Review review = new Review("model-failure-1", 1, "Брак");
        when(reviewRepository.findById(review.reviewId())).thenReturn(Optional.empty());
        when(sentimentModel.predict(review.text())).thenThrow(new IllegalStateException("model failed"));

        assertThrows(IllegalStateException.class, () -> useCase.execute(review));

        verify(reviewRepository, never()).save(any(), any());
        verifyNoInteractions(audit, metrics);
    }

    private static ClassificationResult result(String reviewId, boolean critical) {
        return new ClassificationResult(
                reviewId,
                Sentiment.NEGATIVE,
                -2.5,
                critical,
                critical ? "LOW_RATING" : "NONE",
                critical ? QualityNotificationStatus.QUEUED : QualityNotificationStatus.NOT_REQUIRED,
                "test-model",
                NOW
        );
    }

    private static String fingerprint(Review review) throws Exception {
        byte[] source = (review.rating() + "\n" + review.text()).getBytes(StandardCharsets.UTF_8);
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source));
    }
}
