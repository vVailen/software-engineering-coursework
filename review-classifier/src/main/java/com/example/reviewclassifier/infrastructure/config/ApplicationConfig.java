package com.example.reviewclassifier.infrastructure.config;

import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

@Configuration
public class ApplicationConfig {
    @Bean
    public CriticalReviewPolicy criticalReviewPolicy(ReviewProperties properties) {
        return new CriticalReviewPolicy(properties.getCritical().getMaxRating());
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public HttpClient httpClient(ReviewProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getQuality().getRequestTimeoutMs()))
                .build();
    }
}
