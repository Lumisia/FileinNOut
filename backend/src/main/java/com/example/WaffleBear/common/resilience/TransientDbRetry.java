package com.example.WaffleBear.common.resilience;

import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * One retry, at one layer (app → DB), for the only DB failure that is safe to repeat without an idempotency key:
 * the connection broke while the transaction was being opened, so no SQL of that transaction ran.
 *
 * <p>P3 rehearsal: when the DB side closed pooled connections (cutover or DB restart), a request could get a
 * connection the pool still thought was alive and fail in {@code setAutoCommit} with SQLState 08xxx → 500.
 * A second attempt asks the pool again, and the pool then validates or creates a new connection.
 *
 * <p>Standards: Microsoft Retry pattern / transient-fault guidance (retry transient faults only, at most one
 * immediate retry, a retry budget, no retries stacked across layers), AWS Builders' Library (retry at a single
 * point, exponential backoff with jitter), Google SRE (per-request retry limit plus a per-process budget).
 * Each attempt runs the whole supplier again, so callers must open their transaction inside the supplier
 * (a fresh transaction per attempt, as in Spring's AOP retry example).
 */
@Slf4j
@Component
public class TransientDbRetry {

    /** First call plus one retry (Resilience4j counts the first call as an attempt). */
    static final int MAX_ATTEMPTS = 2;

    private final Retry retry;
    private final RetryBudget budget;

    public TransientDbRetry() {
        this(new RetryBudget(10, 10.0));
    }

    TransientDbRetry(RetryBudget budget) {
        this.budget = budget;
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(MAX_ATTEMPTS)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(50), 2.0, 0.5))
                .retryOnException(this::shouldRetry)
                .build();
        this.retry = Retry.of("transient-db", config);
        this.retry.getEventPublisher().onRetry(event -> log.warn(
                "DB connection failed while opening a transaction; retrying once (attempt {}, wait {} ms): {}",
                event.getNumberOfRetryAttempts(), event.getWaitInterval().toMillis(), rootMessage(event.getLastThrowable())));
    }

    public <T> T call(Supplier<T> action) {
        Attempts attempts = new Attempts();
        return Retry.decorateSupplier(retry, () -> attempts.run(action)).get();
    }

    /**
     * Classification only (no side effects): Resilience4j also calls this after the last attempt, so spending a
     * budget token here would cost two tokens for one real retry (Resilience4j 2.4.0 RetryImpl.onError).
     */
    boolean shouldRetry(Throwable failure) {
        return isConnectionFailureBeforeWork(failure) && hasTimeLeft();
    }

    /**
     * Per-call state. The deadline and the budget are checked when the second attempt is about to start, after the
     * jittered wait: a deadline that passed during the wait, or an empty budget, ends the call with the first failure.
     */
    private final class Attempts {
        private int count;
        private RuntimeException lastFailure;

        <T> T run(Supplier<T> action) {
            if (++count > 1 && (!hasTimeLeft() || !budget.tryAcquire())) {
                log.warn("DB retry not started: request deadline passed or retry budget empty");
                RuntimeException original = lastFailure;
                lastFailure = null;
                throw original;
            }
            try {
                return action.get();
            } catch (RuntimeException failure) {
                lastFailure = failure;
                throw failure;
            }
        }
    }

    /**
     * True only when opening the transaction failed (Spring {@link CannotCreateTransactionException}) because of a
     * connection-class SQL error (SQLState class 08). A pool acquisition timeout
     * ({@link SQLTransientConnectionException} from HikariCP) is not retried: the pool already waited its full
     * connection-timeout, and waiting again would only spend the user's remaining time.
     */
    static boolean isConnectionFailureBeforeWork(Throwable failure) {
        if (!(failure instanceof CannotCreateTransactionException)) {
            return false;
        }
        boolean connectionClass = false;
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SQLTransientConnectionException) {
                return false;
            }
            if (t instanceof SQLException sql && sql.getSQLState() != null && sql.getSQLState().startsWith("08")) {
                connectionClass = true;
            }
        }
        return connectionClass;
    }

    /**
     * DB failures that are temporary (answer 503 + Retry-After, the client may try again): no connection, a lock
     * wait timeout or deadlock that the DB rolled back, a statement or transaction timeout. Errors that would fail
     * the same way again (SQL grammar, constraint, mapping) are not in this set.
     */
    public static boolean isTemporaryDbFailure(Throwable failure) {
        return failure instanceof TransientDataAccessException
                || failure instanceof RecoverableDataAccessException
                || failure instanceof DataAccessResourceFailureException
                || failure instanceof CannotCreateTransactionException
                || failure instanceof TransactionTimedOutException;
    }

    private static boolean hasTimeLeft() {
        return RequestDeadline.current().map(deadline -> !deadline.isExpired()).orElse(true);
    }

    private static String rootMessage(Throwable failure) {
        Throwable root = failure;
        while (root != null && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root == null ? "-" : root.getClass().getSimpleName() + ": " + root.getMessage();
    }

    /**
     * Process-wide retry budget (token bucket): at most {@code capacity} retries in a burst, refilled at
     * {@code refillPerSecond}. When the DB is really down every request fails anyway; the budget stops retries
     * from doubling the load at that moment (Google SRE "retry budget", gRPC retry throttling).
     */
    static final class RetryBudget {
        private final double capacity;
        private final double refillPerNano;
        private double tokens;
        private long lastRefillNanos;

        RetryBudget(int capacity, double refillPerSecond) {
            this.capacity = capacity;
            this.refillPerNano = refillPerSecond / 1_000_000_000.0;
            this.tokens = capacity;
            this.lastRefillNanos = System.nanoTime();
        }

        synchronized boolean tryAcquire() {
            long now = System.nanoTime();
            tokens = Math.min(capacity, tokens + (now - lastRefillNanos) * refillPerNano);
            lastRefillNanos = now;
            if (tokens < 1.0) {
                return false;
            }
            tokens -= 1.0;
            return true;
        }
    }
}
