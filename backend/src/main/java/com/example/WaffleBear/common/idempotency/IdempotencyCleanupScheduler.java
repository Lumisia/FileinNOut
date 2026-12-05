package com.example.WaffleBear.common.idempotency;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Keys are kept for a limited time (IETF Idempotency-Key draft: the server publishes an expiry policy;
 * Stripe keeps keys for 24 hours). Every pod runs this; the delete is safe to repeat.
 */
@Slf4j
@Component
public class IdempotencyCleanupScheduler {

    private final IdempotencyRecordRepository repository;
    private final long retentionHours;

    public IdempotencyCleanupScheduler(IdempotencyRecordRepository repository,
                                       @Value("${app.idempotency.retention-hours:24}") long retentionHours) {
        this.repository = repository;
        this.retentionHours = retentionHours;
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 300_000L)
    public void deleteExpired() {
        try {
            int deleted = repository.deleteCreatedBefore(LocalDateTime.now().minusHours(retentionHours));
            if (deleted > 0) {
                log.info("Deleted {} idempotency records older than {} hours", deleted, retentionHours);
            }
        } catch (RuntimeException e) {
            log.warn("Idempotency cleanup failed; will retry next run: {}", e.toString());
        }
    }
}
