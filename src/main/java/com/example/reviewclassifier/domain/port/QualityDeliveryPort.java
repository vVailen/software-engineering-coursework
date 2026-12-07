package com.example.reviewclassifier.domain.port;

import com.example.reviewclassifier.domain.model.QualityNotification;

public interface QualityDeliveryPort {
    boolean isConfigured();
    void deliver(QualityNotification notification);
}
