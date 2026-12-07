package com.example.reviewclassifier.adapters.inbound.http;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @NotBlank(message = "reviewId обязателен")
        @Size(max = 128, message = "reviewId не должен превышать 128 символов")
        String reviewId,

        @NotNull(message = "rating обязателен")
        @Min(value = 1, message = "rating должен быть от 1 до 5")
        @Max(value = 5, message = "rating должен быть от 1 до 5")
        Integer rating,

        @NotBlank(message = "text обязателен")
        @Size(max = 5000, message = "text не должен превышать 5000 символов")
        String text
) {
}
