package com.example.reviewclassifier.domain.port;

import com.example.reviewclassifier.domain.model.SentimentPrediction;

public interface SentimentModelPort {
    SentimentPrediction predict(String text);
}
