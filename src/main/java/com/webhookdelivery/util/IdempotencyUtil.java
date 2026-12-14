package com.webhookdelivery.util;

import java.util.UUID;

public final class IdempotencyUtil {

    private IdempotencyUtil() {
    }

    /** Redis key remembering which event a tenant's Idempotency-Key created. */
    public static String cacheKey(UUID tenantId, String idempotencyKey) {
        return "idempotency:" + tenantId + ":" + idempotencyKey;
    }
}
