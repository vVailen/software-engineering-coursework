package com.example.reviewclassifier.adapters.inbound.http;

import java.time.Instant;

public record ErrorResponse(
        String code,
        String message,
        String traceId,
        Instant timestamp
) {
}
