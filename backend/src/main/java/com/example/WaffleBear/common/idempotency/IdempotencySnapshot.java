package com.example.WaffleBear.common.idempotency;

import java.time.LocalDateTime;

/**
 * Read-only view of a record, loaded with a constructor query so it always comes from the database and never
 * from an entity already cached in the request's persistence context (open-in-view keeps one per request).
 */
public record IdempotencySnapshot(
        Long idx,
        String requestHash,
        IdempotencyRecord.Status status,
        String lockToken,
        LocalDateTime lockedAt,
        String responseBody) {
}
