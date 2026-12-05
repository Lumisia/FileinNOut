package com.example.WaffleBear.common.resilience;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 재시도 판별식(무엇을 다시 해도 되는가)과 횟수·예산·기한. */
class TransientDbRetryTest {

    /** P3 앱 로그와 같은 원인 사슬: 거래 시작 실패 ← Hibernate begin 실패 ← 소켓 오류(SQLState 08000). */
    static CannotCreateTransactionException deadConnectionAtBegin() {
        SQLNonTransientConnectionException socket = new SQLNonTransientConnectionException("(conn=2938) Socket error", "08000");
        return new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
                new org.hibernate.TransactionException("JDBC begin transaction failed: ", socket));
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void retriesOnlyConnectionFailuresWhileOpeningTransaction() {
        assertThat(TransientDbRetry.isConnectionFailureBeforeWork(deadConnectionAtBegin())).isTrue();

        // 풀 대기 시간 초과: 이미 connection-timeout만큼 기다렸으니 다시 기다리지 않는다
        assertThat(TransientDbRetry.isConnectionFailureBeforeWork(new CannotCreateTransactionException("pool",
                new SQLTransientConnectionException("HikariPool-1 - Connection is not available", "08001")))).isFalse();
        // 거래 시작이 아닌 단계(쿼리 도중)의 연결 오류: SQL이 이미 실행됐을 수 있다
        assertThat(TransientDbRetry.isConnectionFailureBeforeWork(new DataAccessResourceFailureException("query",
                new SQLNonTransientConnectionException("Socket error", "08000")))).isFalse();
        // 연결 계열(08)이 아닌 오류
        assertThat(TransientDbRetry.isConnectionFailureBeforeWork(new CannotCreateTransactionException("syntax",
                new SQLException("syntax", "42000")))).isFalse();
        assertThat(TransientDbRetry.isConnectionFailureBeforeWork(new IllegalStateException("other"))).isFalse();
    }

    @Test
    void retriesOnceThenSucceeds() {
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(10, 10.0));
        AtomicInteger attempts = new AtomicInteger();

        String result = retry.call(() -> {
            if (attempts.incrementAndGet() == 1) {
                throw deadConnectionAtBegin();
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(attempts).hasValue(2);
    }

    @Test
    void neverMoreThanTwoAttempts() {
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(10, 10.0));
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> retry.call(() -> {
            attempts.incrementAndGet();
            throw deadConnectionAtBegin();
        })).isInstanceOf(CannotCreateTransactionException.class);
        assertThat(attempts).hasValue(2);
    }

    @Test
    void nonRetryableFailureIsNotRepeated() {
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(10, 10.0));
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> retry.call(() -> {
            attempts.incrementAndGet();
            throw new DataAccessResourceFailureException("mid-query", new SQLNonTransientConnectionException("x", "08000"));
        })).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(attempts).hasValue(1);
    }

    @Test
    void budgetStopsRetriesWhenManyRequestsFail() {
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(1, 0.0));
        AtomicInteger attempts = new AtomicInteger();
        Runnable failingCall = () -> {
            try {
                retry.call(() -> {
                    attempts.incrementAndGet();
                    throw deadConnectionAtBegin();
                });
            } catch (CannotCreateTransactionException expected) {
                // counted below
            }
        };

        failingCall.run();   // 1st request: first try + 1 retry (uses the only token)
        failingCall.run();   // 2nd request: budget empty, no retry
        assertThat(attempts).hasValue(3);
    }

    /**
     * Resilience4j는 마지막 시도가 실패해도 재시도 판별식을 부른다. 판별식에서 토큰을 쓰면
     * 실제 재시도 한 번에 토큰 두 개가 빠진다. 토큰은 두 번째 시도를 실제로 시작할 때만 써야 한다.
     */
    @Test
    void budgetTokenIsSpentOnlyWhenARetryActuallyRuns() {
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(2, 0.0));
        AtomicInteger attempts = new AtomicInteger();
        Runnable failingCall = () -> {
            try {
                retry.call(() -> {
                    attempts.incrementAndGet();
                    throw deadConnectionAtBegin();
                });
            } catch (CannotCreateTransactionException expected) {
                // counted below
            }
        };

        failingCall.run();   // 1st request: 2 attempts, 1 token
        failingCall.run();   // 2nd request: 2 attempts, last token
        failingCall.run();   // 3rd request: budget empty, 1 attempt
        assertThat(attempts).hasValue(5);
    }

    /** 기한은 재시도 대기(지터) 뒤, 두 번째 시도를 시작하기 직전에 다시 본다. 실패하면 원래 오류를 그대로 낸다. */
    @Test
    void deadlineThatPassesDuringBackoffStopsTheRetry() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(30));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(10, 10.0));
        AtomicInteger attempts = new AtomicInteger();
        CannotCreateTransactionException first = deadConnectionAtBegin();

        // 첫 시도가 15 ms 걸려 실패 → 판별 시점엔 기한이 남음 → 대기(최소 25 ms) 뒤엔 기한(30 ms)이 지남
        assertThatThrownBy(() -> retry.call(() -> {
            attempts.incrementAndGet();
            sleep(15);
            throw first;
        })).isSameAs(first);
        assertThat(attempts).hasValue(1);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void noRetryAfterTheRequestDeadline() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(0));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        TransientDbRetry retry = new TransientDbRetry(new TransientDbRetry.RetryBudget(10, 10.0));
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> retry.call(() -> {
            attempts.incrementAndGet();
            throw deadConnectionAtBegin();
        })).isInstanceOf(CannotCreateTransactionException.class);
        assertThat(attempts).hasValue(1);
    }
}
