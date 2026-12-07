package com.example.reviewclassifier.domain;

import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CriticalReviewPolicyTest {
    private final CriticalReviewPolicy policy = new CriticalReviewPolicy(2);

    @Test
    void ratingsOneAndTwoAreCritical() {
        assertTrue(policy.isCritical(1));
        assertTrue(policy.isCritical(2));
    }

    @Test
    void ratingsThreeToFiveAreNotCritical() {
        assertFalse(policy.isCritical(3));
        assertFalse(policy.isCritical(4));
        assertFalse(policy.isCritical(5));
    }

    @Test
    void invalidConfiguredThresholdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CriticalReviewPolicy(0));
        assertThrows(IllegalArgumentException.class, () -> new CriticalReviewPolicy(6));
    }
}
