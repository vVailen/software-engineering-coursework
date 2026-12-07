package com.example.reviewclassifier.adapters.inbound.http;

import com.example.reviewclassifier.application.usecase.ClassifyReviewUseCase;
import com.example.reviewclassifier.domain.model.Review;
import com.example.reviewclassifier.domain.model.ClassificationResult;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reviews")
public class ReviewController {
    private final ClassifyReviewUseCase classifyReviewUseCase;

    public ReviewController(ClassifyReviewUseCase classifyReviewUseCase) {
        this.classifyReviewUseCase = classifyReviewUseCase;
    }

    @PostMapping("/classify")
    public ResponseEntity<ReviewResponse> classify(@Valid @RequestBody ReviewRequest request) {
        Review review = new Review(request.reviewId(), request.rating(), request.text());
        ClassificationResult result = classifyReviewUseCase.execute(review);
        ReviewResponse response = ReviewResponse.from(result);

        if (result.critical()) {
            return ResponseEntity.accepted().body(response);
        }
        return ResponseEntity.ok(response);
    }
}
