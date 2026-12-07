package com.example.reviewclassifier.adapters.outbound.model;

import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSentimentModelAdapterTest {

    /**
     * Mirrors {@code review.model.demo-weights} from application.yml so that the expectations
     * below are exactly the scores of the really configured demo model. The end-to-end check
     * of the YAML itself lives in ReviewClassificationHttpIntegrationTest.
     */
    private static final Map<String, Double> DICTIONARY = Map.ofEntries(
            Map.entry("хороший", 2.0),
            Map.entry("отличное", 2.0),
            Map.entry("отличный", 2.0),
            Map.entry("понравился", 1.8),
            Map.entry("рекомендую", 1.5),
            Map.entry("быстро", 0.8),
            Map.entry("ужасный", -2.0),
            Map.entry("ужасно", -2.0),
            Map.entry("брак", -2.5),
            Map.entry("браком", -2.5),
            Map.entry("сломался", -2.0),
            Map.entry("плохой", -1.5),
            Map.entry("проблема", -1.0),
            Map.entry("задержка", -1.0),
            Map.entry("не", -0.4)
    );

    private static DemoSentimentModelAdapter adapter(double positiveThreshold) {
        ReviewProperties properties = new ReviewProperties();
        properties.getModel().setVersion("sentiment_v1");
        properties.getModel().setPositiveThreshold(positiveThreshold);
        properties.getModel().setDemoWeights(new LinkedHashMap<>(DICTIONARY));
        return new DemoSentimentModelAdapter(properties);
    }

    private static SentimentPrediction predict(String text) {
        return adapter(0.0).predict(text);
    }

    // 1-6: single words and phrases against the configured weights.
    @ParameterizedTest(name = "[{index}] \"{0}\" -> score {1}, {2}")
    @CsvSource(value = {
            "хороший                              |  2.0 | POSITIVE",
            "отличный                             |  2.0 | POSITIVE",
            "браком                               | -2.5 | NEGATIVE",
            "сломался                             | -2.0 | NEGATIVE",
            "браком сломался                      | -4.5 | NEGATIVE",
            "отличный товар понравился рекомендую |  5.3 | POSITIVE"
    }, delimiterString = "|")
    void knownWordsAreScoredWithConfiguredWeights(String text, double expectedScore, Sentiment expectedSentiment) {
        SentimentPrediction prediction = predict(text);

        assertEquals(expectedScore, prediction.score(), 1e-9);
        assertEquals(expectedSentiment, prediction.sentiment());
        assertEquals("sentiment_v1-demo", prediction.modelVersion());
    }

    // 7: upper-case / mixed-case text.
    @Test
    void upperCaseTextIsMatchedCaseInsensitively() {
        SentimentPrediction positive = predict("ХОРОШИЙ, Отличный!");
        assertEquals(4.0, positive.score(), 1e-9);
        assertEquals(Sentiment.POSITIVE, positive.sentiment());

        SentimentPrediction negative = predict("БРАКОМ СЛОМАЛСЯ");
        assertEquals(-4.5, negative.score(), 1e-9);
        assertEquals(Sentiment.NEGATIVE, negative.sentiment());
    }

    // 8: punctuation and whitespace are not part of the tokens.
    @Test
    void punctuationAndWhitespaceAreIgnoredDuringTokenization() {
        SentimentPrediction prediction = predict("Отличный!!! товар,\n\t понравился...   рекомендую?!");

        assertEquals(5.3, prediction.score(), 1e-9);
        assertEquals(Sentiment.POSITIVE, prediction.sentiment());
    }

    // 9: real words, but none of them is in the vocabulary.
    @Test
    void textWithoutKnownWordsScoresZeroAndIsNegative() {
        SentimentPrediction prediction = predict("Нейтральный текст без словарных слов");

        assertEquals(0.0, prediction.score(), 1e-9);
        assertEquals(Sentiment.NEGATIVE, prediction.sentiment());
    }

    // 10: empty / blank text never reaches the scoring.
    @Test
    void blankTextIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> predict(""));
        assertThrows(IllegalArgumentException.class, () -> predict("   "));
        assertThrows(IllegalArgumentException.class, () -> predict(null));
    }

    @Test
    void scoreEqualToPositiveThresholdIsNotPositive() {
        SentimentPrediction prediction = adapter(2.0).predict("хороший");

        assertEquals(2.0, prediction.score(), 1e-9);
        assertEquals(Sentiment.NEGATIVE, prediction.sentiment());
    }

    @Test
    void configuredWeightKeysAreLowerCased() {
        ReviewProperties properties = new ReviewProperties();
        properties.getModel().setDemoWeights(new LinkedHashMap<>(Map.of("ХОРОШИЙ", 2.0)));

        SentimentPrediction prediction = new DemoSentimentModelAdapter(properties).predict("хороший");

        assertEquals(2.0, prediction.score(), 1e-9);
    }

    @Test
    void emptyWeightsAreRejectedAtStartup() {
        ReviewProperties properties = new ReviewProperties();
        properties.getModel().setDemoWeights(new LinkedHashMap<>());

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new DemoSentimentModelAdapter(properties)
        );
        assertTrue(exception.getMessage().contains("review.model.demo-weights"));
    }
}
