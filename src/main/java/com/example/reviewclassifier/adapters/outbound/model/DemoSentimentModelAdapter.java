package com.example.reviewclassifier.adapters.outbound.model;

import com.example.reviewclassifier.domain.exception.ModelUnavailableException;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.domain.port.SentimentModelPort;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(name = "review.model.type", havingValue = "demo", matchIfMissing = true)
public class DemoSentimentModelAdapter implements SentimentModelPort {
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]+");

    private final Map<String, Double> weights;
    private final double positiveThreshold;
    private final String modelVersion;

    public DemoSentimentModelAdapter(ReviewProperties properties) {
        Map<String, Double> configured = properties.getModel().getDemoWeights();
        if (configured == null || configured.isEmpty()) {
            throw new IllegalStateException("review.model.demo-weights must not be empty");
        }

        Map<String, Double> normalized = new HashMap<>();
        configured.forEach((word, weight) ->
                normalized.put(word.toLowerCase(Locale.ROOT), weight));
        this.weights = Map.copyOf(normalized);
        this.positiveThreshold = properties.getModel().getPositiveThreshold();
        this.modelVersion = properties.getModel().getVersion() + "-demo";
    }

    @Override
    public SentimentPrediction predict(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Review text must not be blank");
        }

        double score = 0.0;
        var matcher = WORDS.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            score += weights.getOrDefault(matcher.group(), 0.0);
        }

        Sentiment sentiment = score > positiveThreshold ? Sentiment.POSITIVE : Sentiment.NEGATIVE;
        return new SentimentPrediction(sentiment, score, modelVersion);
    }
}
