package com.webhookdelivery.util;

import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.enums.EventStatus;
import java.util.Collection;
import java.util.Optional;

/** Pure rollup of each webhook's latest delivery status into the event status. */
public final class EventStatusRollup {

    private EventStatusRollup() {}

    /** Empty while any webhook is not terminal (SUCCESS or DLQ): the event stays PENDING. */
    public static Optional<EventStatus> of(Collection<DeliveryStatus> latestStatuses) {
        if (latestStatuses.isEmpty() || !latestStatuses.stream().allMatch(EventStatusRollup::isTerminal)) {
            return Optional.empty();
        }
        long successes = latestStatuses.stream()
                .filter(status -> status == DeliveryStatus.SUCCESS)
                .count();
        if (successes == latestStatuses.size()) {
            return Optional.of(EventStatus.DELIVERED);
        }
        return Optional.of(successes == 0 ? EventStatus.FAILED : EventStatus.PARTIAL_FAILURE);
    }

    private static boolean isTerminal(DeliveryStatus status) {
        return status == DeliveryStatus.SUCCESS || status == DeliveryStatus.DLQ;
    }
}
