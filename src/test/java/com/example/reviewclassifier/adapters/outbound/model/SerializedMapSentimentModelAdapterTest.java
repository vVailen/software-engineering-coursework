package com.example.reviewclassifier.adapters.outbound.model;

import com.example.reviewclassifier.domain.exception.ModelUnavailableException;
import com.example.reviewclassifier.domain.model.Sentiment;
import com.example.reviewclassifier.domain.model.SentimentPrediction;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SerializedMapSentimentModelAdapterTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void loadsTrustedSerializedHashMapAndPredictsCaseInsensitively() throws Exception {
        Path modelFile = writeModel(new HashMap<>(Map.of(
                "GOOD", 2.0,
                "bad", -1.5
        )));
        ReviewProperties properties = properties(modelFile);
        properties.getModel().setVersion("serialized-test");

        SerializedMapSentimentModelAdapter adapter = new SerializedMapSentimentModelAdapter(properties);
        adapter.loadModelOnceAtStartup();

        SentimentPrediction positive = adapter.predict("GOOD good!");
        assertEquals(4.0, positive.score(), 1e-9);
        assertEquals(Sentiment.POSITIVE, positive.sentiment());
        assertEquals("serialized-test", positive.modelVersion());

        SentimentPrediction negative = adapter.predict("BAD");
        assertEquals(-1.5, negative.score(), 1e-9);
        assertEquals(Sentiment.NEGATIVE, negative.sentiment());
    }

    @Test
    void rejectsMissingModelFile() {
        Path missing = temporaryDirectory.resolve("missing-model.bin");
        SerializedMapSentimentModelAdapter adapter =
                new SerializedMapSentimentModelAdapter(properties(missing));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                adapter::loadModelOnceAtStartup
        );

        assertTrue(exception.getMessage().contains("Model file does not exist"));
    }

    @Test
    void rejectsEmptyModel() throws Exception {
        Path modelFile = writeModel(new HashMap<String, Double>());
        SerializedMapSentimentModelAdapter adapter =
                new SerializedMapSentimentModelAdapter(properties(modelFile));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                adapter::loadModelOnceAtStartup
        );

        assertTrue(exception.getMessage().contains("Model contains no weights"));
    }

    @Test
    void rejectsNonFiniteWeights() throws Exception {
        Path modelFile = writeModel(new HashMap<>(Map.of("broken", Double.NaN)));
        SerializedMapSentimentModelAdapter adapter =
                new SerializedMapSentimentModelAdapter(properties(modelFile));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                adapter::loadModelOnceAtStartup
        );

        assertTrue(exception.getMessage().contains("invalid weight entry"));
    }

    @Test
    void objectInputFilterRejectsUnexpectedSerializedClasses() throws Exception {
        Path modelFile = writeModel(new Date());
        SerializedMapSentimentModelAdapter adapter =
                new SerializedMapSentimentModelAdapter(properties(modelFile));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                adapter::loadModelOnceAtStartup
        );

        assertTrue(exception.getMessage().contains("Could not load serialized model"));
    }

    @Test
    void predictionBeforeSuccessfulModelLoadingReportsModelUnavailable() {
        SerializedMapSentimentModelAdapter adapter =
                new SerializedMapSentimentModelAdapter(properties(temporaryDirectory.resolve("not-loaded.bin")));

        assertThrows(ModelUnavailableException.class, () -> adapter.predict("good"));
    }

    private Path writeModel(Object model) throws Exception {
        Path file = temporaryDirectory.resolve("model-" + System.nanoTime() + ".bin");
        try (ObjectOutputStream output = new ObjectOutputStream(Files.newOutputStream(file))) {
            output.writeObject(model);
        }
        return file;
    }

    private static ReviewProperties properties(Path modelFile) {
        ReviewProperties properties = new ReviewProperties();
        properties.getModel().setPath(modelFile.toString());
        properties.getModel().setVersion("sentiment_v1");
        properties.getModel().setPositiveThreshold(0.0);
        return properties;
    }
}
