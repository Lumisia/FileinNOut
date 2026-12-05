package com.example.WaffleBear.common.idempotency;

import com.example.WaffleBear.common.exception.ApiStatusException;
import com.example.WaffleBear.common.model.BaseResponseStatus;
import com.example.WaffleBear.common.resilience.RequestDeadline;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Server side of the {@code Idempotency-Key} request header (IETF draft-ietf-httpapi-idempotency-key-header,
 * the same model as Stripe and the AWS Builders' Library "Making retries safe with idempotent APIs").
 *
 * <ol>
 *   <li>Claim the key in its own short transaction: insert an IN_PROGRESS row with a random lock token.</li>
 *   <li>If the key already exists: a different payload is 422, a finished request is replayed, a running one is
 *       409, and a claim whose lease ran out (its pod died) is taken over by compare-and-set on the token.</li>
 *   <li>Business transaction: lock the row only if this request still owns it, do the write, store the response
 *       and mark COMPLETED, then commit once. The write and the stored response commit together or not at all.</li>
 *   <li>On failure, delete the claim (only if still ours and still IN_PROGRESS) so the client's retry runs again.</li>
 * </ol>
 *
 * Only successful responses are stored. Errors are not replayed: the retry runs the operation again.
 *
 * <p>The claim INSERT goes through JDBC, not the JPA session: with open-in-view the request's Hibernate Session is
 * shared, and "a session is considered to be unusable after any of its methods throws an exception" (Hibernate ORM 6.4
 * Introduction §5.4). An expected duplicate key must therefore never reach Hibernate. The key is looked up first, so the
 * common replay/409/422 cases do not insert at all; the unique index only settles a race.
 *
 * <p>The claim and business transactions get the request's remaining deadline as their timeout, which Hibernate and
 * Spring JDBC apply as the JDBC statement timeout, so a lock wait (innodb_lock_wait_timeout is 50 s) cannot outlive
 * the client by much (Google SRE deadline propagation). It is a cap, not the exact deadline: the explicit deadline
 * checks before the claim, before and after the row lock and before commit stop the work on time. Releasing a failed
 * claim is cleanup and does not use the request deadline, so it still runs after the deadline has passed.
 */
@Slf4j
@Service
public class IdempotencyService {

    public static final String HEADER = "Idempotency-Key";
    /** Same response header name Stripe uses to mark a replayed response. */
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    /**
     * UUIDs and other opaque tokens; no spaces, quotes or control characters. The value may also come as an RFC 9651
     * sf-string ({@code "..."}, the form IETF draft-ietf-httpapi-idempotency-key-header-09 §2 uses); the quotes are
     * removed first. Because quotes and backslashes are not allowed inside, no escape handling is needed.
     */
    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private static final String CLAIM_SQL = """
            insert into idempotency_record
                (user_idx, operation, idempotency_key, key_hash, request_hash, status, lock_token, locked_at, created_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)""";
    private static final String CLAIMED_IDX_SQL =
            "select idx from idempotency_record where user_idx = ? and operation = ? and key_hash = ?";

    private final IdempotencyRecordRepository repository;
    private final PlatformTransactionManager transactionManager;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final Duration lease;
    private final Clock clock;

    @Autowired
    public IdempotencyService(IdempotencyRecordRepository repository,
                              PlatformTransactionManager transactionManager,
                              JdbcTemplate jdbc,
                              ObjectMapper objectMapper,
                              @Value("${app.idempotency.lease-seconds:60}") long leaseSeconds) {
        this(repository, transactionManager, jdbc, objectMapper, Duration.ofSeconds(leaseSeconds), Clock.systemDefaultZone());
    }

    IdempotencyService(IdempotencyRecordRepository repository, PlatformTransactionManager transactionManager,
                       JdbcTemplate jdbc, ObjectMapper objectMapper, Duration lease, Clock clock) {
        this.repository = repository;
        this.transactionManager = transactionManager;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.lease = lease;
        this.clock = clock;
    }

    public record Result<T>(T body, boolean replayed) {
        public static <T> Result<T> fresh(T body) {
            return new Result<>(body, false);
        }
    }

    /**
     * Runs {@code action} at most once per (user, operation, key). {@code action} must do its writes through
     * the current transaction (repositories do), so they commit together with the stored response.
     */
    public <T> Result<T> execute(Long userIdx, String operation, String rawKey, String requestFingerprint,
                                 Class<T> responseType, Supplier<T> action) {
        String key = parseKey(rawKey);
        String requestHash = sha256(operation + "\n" + requestFingerprint);
        RequestDeadline.checkCurrent("before-claim");

        Claim claim = claim(userIdx, operation, key, requestHash);
        if (claim.replayBody() != null) {
            return new Result<>(fromJson(claim.replayBody(), responseType), true);
        }

        try {
            T body = newTransaction().execute(status -> {
                RequestDeadline.checkCurrent("before-write");
                if (repository.lockIfOwned(claim.idx(), claim.token(), now()) != 1) {
                    throw inProgress();
                }
                // 행 잠금을 기다리는 동안 기한이 지났을 수 있다: 업무 쓰기를 시작하기 전에 다시 본다
                RequestDeadline.checkCurrent("after-lock");
                T value = action.get();
                if (repository.complete(claim.idx(), claim.token(), HttpStatus.OK.value(), toJson(value), now()) != 1) {
                    throw inProgress();
                }
                RequestDeadline.checkCurrent("before-commit");
                return value;
            });
            return Result.fresh(body);
        } catch (RuntimeException failure) {
            release(claim);
            throw failure;
        }
    }

    private Claim claim(Long userIdx, String operation, String key, String requestHash) {
        String keyHash = IdempotencyRecord.keyHash(key);
        IdempotencySnapshot existing = newTransaction().execute(status ->
                repository.findSnapshotByKeyHash(userIdx, operation, keyHash).orElse(null));
        if (existing == null) {
            String token = UUID.randomUUID().toString();
            LocalDateTime now = now();
            try {
                Long idx = newTransaction().execute(status -> {
                    jdbc.update(CLAIM_SQL, userIdx, operation, key, keyHash, requestHash,
                            IdempotencyRecord.Status.IN_PROGRESS.name(), token, Timestamp.valueOf(now), Timestamp.valueOf(now));
                    return jdbc.queryForObject(CLAIMED_IDX_SQL, Long.class, userIdx, operation, keyHash);
                });
                return new Claim(idx, token, null);
            } catch (DataIntegrityViolationException duplicateKey) {
                // Lost the race to another request with the same key: decide from its row below.
            } catch (PessimisticLockingFailureException lockConflict) {
                // Deadlock or lock wait on the unique index: another request with this key is being claimed now.
                throw inProgress();
            }
            existing = newTransaction().execute(status ->
                    repository.findSnapshotByKeyHash(userIdx, operation, keyHash).orElse(null));
        }
        if (existing == null) {
            // The other attempt failed and released the key between our insert and this read.
            throw inProgress();
        }
        if (!existing.requestHash().equals(requestHash)) {
            throw new ApiStatusException(HttpStatus.UNPROCESSABLE_ENTITY, BaseResponseStatus.IDEMPOTENCY_KEY_REUSED);
        }
        if (existing.status() == IdempotencyRecord.Status.COMPLETED) {
            return new Claim(existing.idx(), null, existing.responseBody());
        }
        if (existing.lockedAt() != null && existing.lockedAt().isAfter(now().minus(lease))) {
            throw inProgress();
        }
        String newToken = UUID.randomUUID().toString();
        IdempotencySnapshot abandoned = existing;
        Integer taken;
        try {
            taken = newTransaction().execute(status ->
                    repository.takeOver(abandoned.idx(), abandoned.lockToken(), newToken, now()));
        } catch (PessimisticLockingFailureException lockConflict) {
            // The original business transaction still holds the row (it is slow, not dead): treat as in progress.
            throw inProgress();
        }
        if (taken == null || taken != 1) {
            throw inProgress();
        }
        log.warn("Idempotency claim taken over after its lease expired: operation={}, recordIdx={}", operation, abandoned.idx());
        return new Claim(abandoned.idx(), newToken, null);
    }

    private void release(Claim claim) {
        try {
            cleanupTransaction().executeWithoutResult(status -> repository.release(claim.idx(), claim.token()));
        } catch (RuntimeException releaseFailure) {
            // The lease expires on its own; a later retry can take the key over.
            log.warn("Could not release idempotency claim recordIdx={}: {}", claim.idx(), releaseFailure.toString());
        }
    }

    /** A new transaction capped by the request's remaining deadline (see {@link #transactionTimeoutSeconds}). */
    private TransactionTemplate newTransaction() {
        TransactionTemplate template = cleanupTransaction();
        template.setTimeout(transactionTimeoutSeconds(RequestDeadline.current().map(RequestDeadline::remainingMillis).orElse(null)));
        return template;
    }

    /** A new transaction without the request deadline (cleanup must still run after the deadline). */
    private TransactionTemplate cleanupTransaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    /**
     * Spring counts transaction timeouts in whole seconds, and Hibernate turns the time left into a JDBC statement
     * timeout by rounding down: a 1 s timeout already fails the first statement ("transaction timeout expired",
     * found in this project's H2 test 12-05). So the remaining time is rounded up and one second is added. The cap is
     * therefore 1–2 s after the deadline. No deadline (no header) keeps the default (no timeout).
     */
    static int transactionTimeoutSeconds(Long remainingMillis) {
        if (remainingMillis == null) {
            return TransactionDefinition.TIMEOUT_DEFAULT;
        }
        long roundedUp = Math.max(1L, (remainingMillis + 999L) / 1000L);
        return (int) Math.min(Integer.MAX_VALUE, roundedUp + 1L);
    }

    /**
     * Accepts an opaque token or the same token as an RFC 9651 sf-string ({@code "..."}). An empty value is not
     * "no key": a client that sent the header wanted protection, so it is rejected instead of silently ignored.
     */
    static String parseKey(String raw) {
        String key = raw == null ? "" : raw.trim();
        if (key.length() >= 2 && key.startsWith("\"") && key.endsWith("\"")) {
            key = key.substring(1, key.length() - 1);
        }
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new ApiStatusException(HttpStatus.BAD_REQUEST, BaseResponseStatus.IDEMPOTENCY_KEY_INVALID);
        }
        return key;
    }

    /**
     * Request fingerprint that keeps types: JSON of the parts, so the folder name "null" and a JSON null differ.
     * Call it with the validated request values in a fixed order.
     */
    public String fingerprint(Object... parts) {
        return toJson(Arrays.asList(parts));
    }

    private static ApiStatusException inProgress() {
        return new ApiStatusException(HttpStatus.CONFLICT, BaseResponseStatus.IDEMPOTENCY_REQUEST_IN_PROGRESS);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store idempotent response", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read stored idempotent response", e);
        }
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Claim(Long idx, String token, String replayBody) {
    }
}
