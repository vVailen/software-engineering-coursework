package com.example.reviewclassifier.adapters.outbound.model;

import com.example.reviewclassifier.domain.exception.ModelUnavailableException;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.domain.port.SentimentModelPort;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(name = "review.model.type", havingValue = "serialized")
public class SerializedMapSentimentModelAdapter implements SentimentModelPort {
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]+");

    private final ReviewProperties properties;
    private volatile Map<String, Double> weights = Map.of();

    public SerializedMapSentimentModelAdapter(ReviewProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void loadModelOnceAtStartup() {
        Path modelPath = Path.of(properties.getModel().getPath());
        if (!Files.isRegularFile(modelPath)) {
            throw new IllegalStateException("Model file does not exist: " + modelPath);
        }

        try (ObjectInputStream input = new ObjectInputStream(Files.newInputStream(modelPath))) {
            input.setObjectInputFilter(info -> {
                if (info.depth() > 10 || info.references() > 1_000_000 || info.arrayLength() > 1_000_000) {
                    return ObjectInputFilter.Status.REJECTED;
                }
                Class<?> type = info.serialClass();
                if (type == null) {
                    return ObjectInputFilter.Status.UNDECIDED;
                }
                // HashMap.readObject() asks the filter to validate its internal
                // Map.Entry[] allocation. Allow only this exact array type; the
                // array length is still bounded by the check above.
                if (type == HashMap.class || type == Map.Entry[].class || type == String.class
                        || type == Double.class || type == Number.class) {
                    return ObjectInputFilter.Status.ALLOWED;
                }
                return ObjectInputFilter.Status.REJECTED;
            });

            Object object = input.readObject();
            if (!(object instanceof Map<?, ?> source)) {
                throw new IllegalStateException("Serialized model must contain Map<String, Double>");
            }

            Map<String, Double> loaded = new HashMap<>();
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                if (!(entry.getKey() instanceof String key)
                        || !(entry.getValue() instanceof Double value)
                        || !Double.isFinite(value)) {
                    throw new IllegalStateException("Model contains an invalid weight entry");
                }
                loaded.put(key.toLowerCase(Locale.ROOT), value);
            }
            if (loaded.isEmpty()) {
                throw new IllegalStateException("Model contains no weights");
            }
            this.weights = Map.copyOf(loaded);
        } catch (IOException | ClassNotFoundException exception) {
            throw new IllegalStateException("Could not load serialized model", exception);
        }
    }

    @Override
    public SentimentPrediction predict(String text) {
        if (weights.isEmpty()) {
            throw new ModelUnavailableException("Model has not been loaded");
        }

        double score = 0.0;
        var matcher = WORDS.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            score += weights.getOrDefault(matcher.group(), 0.0);
        }

        Sentiment sentiment = score > properties.getModel().getPositiveThreshold()
                ? Sentiment.POSITIVE : Sentiment.NEGATIVE;
        return new SentimentPrediction(sentiment, score, properties.getModel().getVersion());
    }
}
