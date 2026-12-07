package com.example.reviewclassifier.adapters.outbound.metrics;

import com.example.reviewclassifier.domain.port.ReviewMetricsPort;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class MicrometerReviewMetricsAdapter implements ReviewMetricsPort {
    private final MeterRegistry registry;

    public MicrometerReviewMetricsAdapter(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void recordClassification(boolean critical, long durationMs) {
        registry.counter("reviews.classified", "critical", Boolean.toString(critical)).increment();
        registry.timer("reviews.classification.duration").record(Duration.ofMillis(durationMs));
    }
}
