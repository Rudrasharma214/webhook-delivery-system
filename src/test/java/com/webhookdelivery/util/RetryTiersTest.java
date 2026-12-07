package com.webhookdelivery.util;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RetryTiersTest {

    private static final List<RetryTiers.Tier> TIERS = List.of(
            new RetryTiers.Tier("retry.1m", Duration.ofMinutes(1)),
            new RetryTiers.Tier("retry.5m", Duration.ofMinutes(5)),
            new RetryTiers.Tier("retry.30m", Duration.ofMinutes(30)));

    @Test
    void failedAttemptsOneToThreeMapToTheMatchingTier() {
        assertThat(RetryTiers.forFailedAttempt(1, TIERS)).contains(TIERS.get(0));
        assertThat(RetryTiers.forFailedAttempt(2, TIERS)).contains(TIERS.get(1));
        assertThat(RetryTiers.forFailedAttempt(3, TIERS)).contains(TIERS.get(2));
    }

    @Test
    void fourthFailureHasNoTierSoItGoesToTheDlq() {
        assertThat(RetryTiers.forFailedAttempt(4, TIERS)).isEmpty();
    }

    @Test
    void invalidAttemptOrNoTiersGivesNoTier() {
        assertThat(RetryTiers.forFailedAttempt(0, TIERS)).isEmpty();
        assertThat(RetryTiers.forFailedAttempt(1, List.of())).isEmpty();
    }
}
