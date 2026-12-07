package com.example.reviewclassifier.domain;

import com.example.reviewclassifier.domain.service.CriticalReviewPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class CriticalReviewPolicyTest {
    private final CriticalReviewPolicy policy = new CriticalReviewPolicy(2);

    @ParameterizedTest
    @CsvSource({
            "1, true",
            "2, true",
            "3, false",
            "4, false",
            "5, false"
    })
    void criticalityIsDeterminedByConfiguredMaximumRating(int rating, boolean expected) {
        assertEquals(expected, policy.isCritical(rating));
    }

    @ParameterizedTest
    @CsvSource({
            "1, LOW_RATING",
            "2, LOW_RATING",
            "3, NONE",
            "4, NONE",
            "5, NONE"
    })
    void policyReturnsReasonConsistentWithCriticality(int rating, String expectedReason) {
        assertEquals(expectedReason, policy.reasonFor(rating));
    }

    @Test
    void thresholdOfOneMarksOnlyOneStarReviewsAsCritical() {
        CriticalReviewPolicy strictPolicy = new CriticalReviewPolicy(1);

        assertTrue(strictPolicy.isCritical(1));
        assertFalse(strictPolicy.isCritical(2));
    }

    @Test
    void thresholdOfFiveMarksAllValidRatingsAsCritical() {
        CriticalReviewPolicy permissivePolicy = new CriticalReviewPolicy(5);

        for (int rating = 1; rating <= 5; rating++) {
            assertTrue(permissivePolicy.isCritical(rating));
        }
    }

    @Test
    void invalidConfiguredThresholdIsRejected() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> new CriticalReviewPolicy(0)),
                () -> assertThrows(IllegalArgumentException.class, () -> new CriticalReviewPolicy(6)),
                () -> assertThrows(IllegalArgumentException.class, () -> new CriticalReviewPolicy(-1))
        );
    }
}
