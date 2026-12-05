package com.example.WaffleBear.common.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * One row per (user, operation, Idempotency-Key). The row is claimed in its own short transaction
 * (IN_PROGRESS + lock token), and the business write and the COMPLETED update commit together.
 * The table lives in the application's own schema, so it moves and replicates with the rest of the data.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(
        name = "idempotency_record",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_idempotency_user_op_keyhash",
                columnNames = {"user_idx", "operation", "key_hash"}),
        indexes = @Index(name = "idx_idempotency_created_at", columnList = "created_at"))
public class IdempotencyRecord {

    public enum Status { IN_PROGRESS, COMPLETED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idx;

    @Column(name = "user_idx", nullable = false)
    private Long userIdx;

    @Column(name = "operation", nullable = false, length = 64)
    private String operation;

    /** The key as the client sent it (for logs and support). Not unique: see {@link #keyHash}. */
    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    /**
     * SHA-256 (lowercase hex) of the key; this column carries the unique constraint. Keys are case-sensitive
     * (IETF draft-ietf-httpapi-idempotency-key-header §2.2), but the schema default collation utf8mb4_unicode_ci
     * compares "Abc" and "abc" as equal. Hex digests have one case only, so the comparison is exact under any collation.
     */
    @Column(name = "key_hash", nullable = false, length = 64)
    private String keyHash;

    /** SHA-256 (hex) of the operation and its request payload; a different payload under the same key is rejected. */
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private Status status;

    @Column(name = "lock_token", length = 36)
    private String lockToken;

    @Column(name = "locked_at")
    private LocalDateTime lockedAt;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    static String keyHash(String idempotencyKey) {
        return IdempotencyService.sha256(idempotencyKey);
    }

    static IdempotencyRecord inProgress(Long userIdx, String operation, String idempotencyKey, String requestHash,
                                        String lockToken, LocalDateTime now) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.userIdx = userIdx;
        record.operation = operation;
        record.idempotencyKey = idempotencyKey;
        record.keyHash = keyHash(idempotencyKey);
        record.requestHash = requestHash;
        record.status = Status.IN_PROGRESS;
        record.lockToken = lockToken;
        record.lockedAt = now;
        record.createdAt = now;
        return record;
    }
}
