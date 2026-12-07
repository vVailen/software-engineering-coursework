package com.example.reviewclassifier.domain.exception;

public class DuplicateReviewException extends RuntimeException {
    public DuplicateReviewException(String message, Throwable cause) {
        super(message, cause);
    }
}
