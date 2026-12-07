package com.example.reviewclassifier.integration;

import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Regression test for the YAML <-> Java configuration contract.
 *
 * <p>The application.yml structure must match {@link ReviewProperties}
 * (prefix {@code review}): {@code review.model.*}, {@code review.critical.*}
 * and {@code review.quality.*}. A mismatch (for example, the {@code model}
 * block placed at the YAML root instead of under {@code review}) previously
 * left {@code review.model.demo-weights} empty and broke the whole
 * application context startup.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reviewtest;DB_CLOSE_DELAY=-1",
        "review.quality.service-url=",
        "review.quality.dispatch-interval-ms=60000"
})
class ReviewPropertiesBindingTest {
    @Autowired
    private ReviewProperties properties;

    @Test
    void demoWeightsBindToMapWithCyrillicKeys() {
        Map<String, Double> weights = properties.getModel().getDemoWeights();

        assertNotNull(weights);
        assertFalse(weights.isEmpty(), "review.model.demo-weights must be bound from application.yml");
        assertEquals(15, weights.size());
        assertEquals(2.0, weights.get("хороший"), 1e-9);
        assertEquals(2.0, weights.get("отличное"), 1e-9);
        assertEquals(-2.5, weights.get("браком"), 1e-9);
        assertEquals(-2.0, weights.get("сломался"), 1e-9);
        assertEquals(-0.4, weights.get("не"), 1e-9);

        weights.keySet().forEach(key ->
                assertFalse(key.contains("[") || key.contains("]"),
                        "bracket notation must be stripped by the binder, but got: " + key));
    }

    @Test
    void modelSectionBindsFromYaml() {
        assertEquals("demo", properties.getModel().getType());
        assertEquals("sentiment_v1", properties.getModel().getVersion());
        assertEquals("./models/sentiment_v1.bin", properties.getModel().getPath());
        assertEquals(0.0, properties.getModel().getPositiveThreshold(), 1e-9);
    }

    @Test
    void criticalAndQualitySectionsBindFromYaml() {
        assertEquals(2, properties.getCritical().getMaxRating());

        // Overridden by the test properties of this context.
        assertEquals("", properties.getQuality().getServiceUrl());
        assertEquals(60000, properties.getQuality().getDispatchIntervalMs());

        // Defaults come from application.yml.
        assertEquals(20, properties.getQuality().getBatchSize());
        assertEquals(10, properties.getQuality().getMaxAttempts());
        assertEquals(15, properties.getQuality().getSlaMinutes());
        assertEquals(3000, properties.getQuality().getRequestTimeoutMs());
    }
}
