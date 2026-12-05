package com.example.WaffleBear.common.exception;

import com.example.WaffleBear.common.model.BaseResponseStatus;
import com.example.WaffleBear.common.resilience.RequestDeadlineExceededException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;

import static org.assertj.core.api.Assertions.assertThat;

/** 409·422·503이 실제 HTTP 상태로 나가는지(기존 BaseException 처리는 모두 400). */
class GlobalExceptionHandlerStatusTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void apiStatusExceptionKeepsItsStatus() {
        ResponseEntity conflict = handler.handleApiStatusException(
                new ApiStatusException(HttpStatus.CONFLICT, BaseResponseStatus.IDEMPOTENCY_REQUEST_IN_PROGRESS));
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getHeaders().getFirst("Retry-After")).isNull();

        ResponseEntity unavailable = handler.handleApiStatusException(
                new ApiStatusException(HttpStatus.SERVICE_UNAVAILABLE, BaseResponseStatus.TEMPORARILY_UNAVAILABLE));
        assertThat(unavailable.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(unavailable.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    void temporaryDbFailureAndExpiredDeadlineAre503() {
        ResponseEntity db = handler.handleTemporarilyUnavailable(new CannotCreateTransactionException("begin"));
        ResponseEntity late = handler.handleTemporarilyUnavailable(new RequestDeadlineExceededException("handler"));

        assertThat(db.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(late.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(db.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    /** Spring이 실제로 어느 처리기를 고르는지 (가장 구체적인 @ExceptionHandler). */
    @Test
    void temporaryDbFailuresRouteTo503AndPermanentOnesDoNot() {
        org.springframework.web.method.annotation.ExceptionHandlerMethodResolver resolver =
                new org.springframework.web.method.annotation.ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

        for (Exception temporary : new Exception[]{
                new org.springframework.dao.CannotAcquireLockException("1205 lock wait timeout"),
                new org.springframework.dao.DeadlockLoserDataAccessException("1213 deadlock", null),
                new org.springframework.dao.QueryTimeoutException("statement timeout"),
                new org.springframework.transaction.TransactionTimedOutException("deadline"),
                new CannotCreateTransactionException("begin")}) {
            assertThat(resolver.resolveMethod(temporary).getName()).as(temporary.getClass().getSimpleName())
                    .isEqualTo("handleTemporarilyUnavailable");
        }
        assertThat(resolver.resolveMethod(new org.springframework.jdbc.BadSqlGrammarException("q", "select",
                new java.sql.SQLException("syntax", "42000"))).getName()).isEqualTo("handleGeneralException");
    }
}
