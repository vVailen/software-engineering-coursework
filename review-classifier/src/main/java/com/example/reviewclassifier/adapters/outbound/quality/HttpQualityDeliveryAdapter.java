package com.example.reviewclassifier.adapters.outbound.quality;

import com.example.reviewclassifier.domain.model.QualityNotification;
import com.example.reviewclassifier.domain.port.QualityDeliveryPort;
import com.example.reviewclassifier.infrastructure.config.ReviewProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Component
public class HttpQualityDeliveryAdapter implements QualityDeliveryPort {
    private final ReviewProperties properties;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public HttpQualityDeliveryAdapter(
            ReviewProperties properties,
            HttpClient httpClient,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isConfigured() {
        return properties.getQuality().getServiceUrl() != null
                && !properties.getQuality().getServiceUrl().isBlank();
    }

    @Override
    public void deliver(QualityNotification notification) {
        if (!isConfigured()) {
            throw new IllegalStateException("QUALITY_SERVICE_URL is not configured");
        }

        final String body;
        try {
            body = objectMapper.writeValueAsString(notification);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize quality notification", exception);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(properties.getQuality().getServiceUrl()))
                .timeout(Duration.ofMillis(properties.getQuality().getRequestTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", notification.reviewId())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        try {
            HttpResponse<Void> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        "Quality service returned HTTP " + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Delivery was interrupted", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not connect to quality service", exception);
        }
    }
}
