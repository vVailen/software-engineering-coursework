package com.example.reviewclassifier.domain.model;

public record SentimentPrediction(Sentiment sentiment, double score, String modelVersion) {
}
