package com.webhookdelivery.util;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Pure retry-tier selection: tier i handles the retry after failed attempt i+1. */
public final class RetryTiers {

    public record Tier(String topic, Duration delay) {
    }

    private RetryTiers() {
    }

    /** The tier for the retry after failedAttempt (1-based), or empty when all retries are used up (-> DLQ). */
    public static Optional<Tier> forFailedAttempt(int failedAttempt, List<Tier> tiers) {
        if (failedAttempt < 1 || failedAttempt > tiers.size()) {
            return Optional.empty();
        }
        return Optional.of(tiers.get(failedAttempt - 1));
    }
}
