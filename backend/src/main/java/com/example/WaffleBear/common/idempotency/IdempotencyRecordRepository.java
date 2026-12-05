package com.example.WaffleBear.common.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * State changes are conditional UPDATE/DELETE statements checked by their row count (compare-and-set on the
 * lock token), so two pods can never both believe they own the same key.
 */
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    @Query("""
            select new com.example.WaffleBear.common.idempotency.IdempotencySnapshot(
                r.idx, r.requestHash, r.status, r.lockToken, r.lockedAt, r.responseBody)
            from IdempotencyRecord r
            where r.userIdx = :userIdx and r.operation = :operation and r.keyHash = :keyHash
            """)
    Optional<IdempotencySnapshot> findSnapshotByKeyHash(@Param("userIdx") Long userIdx,
                                                        @Param("operation") String operation,
                                                        @Param("keyHash") String keyHash);

    /** Lookup by the key as sent; the unique index is on its SHA-256 (see {@link IdempotencyRecord#keyHash}). */
    default Optional<IdempotencySnapshot> findSnapshot(Long userIdx, String operation, String key) {
        return findSnapshotByKeyHash(userIdx, operation, IdempotencyRecord.keyHash(key));
    }

    /** Take over an abandoned claim whose lease ran out. Succeeds for at most one caller. */
    @Modifying
    @Query("""
            update IdempotencyRecord r set r.lockToken = :newToken, r.lockedAt = :now
            where r.idx = :idx and r.status = :inProgress
              and r.lockToken = :oldToken
            """)
    int takeOver(@Param("idx") Long idx, @Param("oldToken") String oldToken,
                 @Param("newToken") String newToken, @Param("now") LocalDateTime now,
                 @Param("inProgress") IdempotencyRecord.Status inProgress);

    default int takeOver(Long idx, String oldToken, String newToken, LocalDateTime now) {
        return takeOver(idx, oldToken, newToken, now, IdempotencyRecord.Status.IN_PROGRESS);
    }

    /**
     * Inside the business transaction: confirm this request still owns the claim and take the row lock until
     * commit. A request whose lease was taken over gets 0 and must not write.
     */
    @Modifying
    @Query("""
            update IdempotencyRecord r set r.lockedAt = :now
            where r.idx = :idx and r.status = :inProgress
              and r.lockToken = :token
            """)
    int lockIfOwned(@Param("idx") Long idx, @Param("token") String token, @Param("now") LocalDateTime now,
                    @Param("inProgress") IdempotencyRecord.Status inProgress);

    default int lockIfOwned(Long idx, String token, LocalDateTime now) {
        return lockIfOwned(idx, token, now, IdempotencyRecord.Status.IN_PROGRESS);
    }

    @Modifying
    @Query("""
            update IdempotencyRecord r
            set r.status = :completed,
                r.responseStatus = :responseStatus, r.responseBody = :responseBody,
                r.completedAt = :now, r.lockToken = null, r.lockedAt = null
            where r.idx = :idx and r.status = :inProgress
              and r.lockToken = :token
            """)
    int complete(@Param("idx") Long idx, @Param("token") String token, @Param("responseStatus") int responseStatus,
                 @Param("responseBody") String responseBody, @Param("now") LocalDateTime now,
                 @Param("inProgress") IdempotencyRecord.Status inProgress,
                 @Param("completed") IdempotencyRecord.Status completed);

    default int complete(Long idx, String token, int responseStatus, String responseBody, LocalDateTime now) {
        return complete(idx, token, responseStatus, responseBody, now,
                IdempotencyRecord.Status.IN_PROGRESS, IdempotencyRecord.Status.COMPLETED);
    }

    /** After a failed attempt: free the key so the client's retry runs the operation again. */
    @Modifying
    @Query("""
            delete from IdempotencyRecord r
            where r.idx = :idx and r.status = :inProgress
              and r.lockToken = :token
            """)
    int release(@Param("idx") Long idx, @Param("token") String token,
                @Param("inProgress") IdempotencyRecord.Status inProgress);

    default int release(Long idx, String token) {
        return release(idx, token, IdempotencyRecord.Status.IN_PROGRESS);
    }

    @Transactional
    @Modifying
    @Query("delete from IdempotencyRecord r where r.createdAt < :before")
    int deleteCreatedBefore(@Param("before") LocalDateTime before);
}
