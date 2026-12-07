package com.webhookdelivery.util;

import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.enums.EventStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EventStatusRollupTest {

    @Test
    void allSuccessIsDelivered() {
        assertThat(EventStatusRollup.of(List.of(DeliveryStatus.SUCCESS, DeliveryStatus.SUCCESS)))
                .contains(EventStatus.DELIVERED);
    }

    @Test
    void mixedSuccessAndDlqIsPartialFailure() {
        assertThat(EventStatusRollup.of(List.of(DeliveryStatus.SUCCESS, DeliveryStatus.DLQ)))
                .contains(EventStatus.PARTIAL_FAILURE);
    }

    @Test
    void allDlqIsFailed() {
        assertThat(EventStatusRollup.of(List.of(DeliveryStatus.DLQ, DeliveryStatus.DLQ)))
                .contains(EventStatus.FAILED);
    }

    @Test
    void staysPendingWhileAnyWebhookIsStillRetrying() {
        assertThat(EventStatusRollup.of(List.of(DeliveryStatus.SUCCESS, DeliveryStatus.RETRY_SCHEDULED))).isEmpty();
    }

    @Test
    void noWebhooksMeansNoStatusChange() {
        assertThat(EventStatusRollup.of(List.of())).isEmpty();
    }
}
