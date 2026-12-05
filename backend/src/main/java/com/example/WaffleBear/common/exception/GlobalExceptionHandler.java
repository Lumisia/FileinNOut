package com.example.WaffleBear.common.exception;

import com.example.WaffleBear.common.model.BaseResponse;
import com.example.WaffleBear.common.model.BaseResponseStatus;
import com.example.WaffleBear.common.resilience.RequestDeadlineExceededException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    static final String RETRY_AFTER_SECONDS = "1";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity handleValidationException(MethodArgumentNotValidException e) {
        Map<String, String> errors = new HashMap<>();

        for(FieldError error : e.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage());
        }

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                BaseResponse.fail(BaseResponseStatus.REQUEST_ERROR, errors)
        );
    }

    @ExceptionHandler(BaseException.class)
    public ResponseEntity handleException(BaseException e) {
        BaseResponseStatus status = e.getStatus();
        int errorCode = status.getCode();
        int statusCode = statusCodeMapper(errorCode);
        BaseResponse response = BaseResponse.fail(status);

        return ResponseEntity
                .status(statusCode)
                .body(response);
    }

    /** 409·422·503 등 상태가 정해진 업무 예외. BaseException(400)보다 구체적이라 이 처리기가 우선한다. */
    @ExceptionHandler(ApiStatusException.class)
    public ResponseEntity handleApiStatusException(ApiStatusException e) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(e.getHttpStatus());
        if (e.getHttpStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
            builder.header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
        return builder.body(BaseResponse.fail(e.getStatus()));
    }

    /**
     * 일시 장애: DB에 잠시 닿지 못함, 잠금 대기 시간 초과·교착(DB가 되돌림), 문장·거래 시간 초과, 요청 기한 지남.
     * 500(서버 버그)이 아니라 503(잠시 뒤 다시 시도)으로 답한다. RFC 9110 §15.6.4 (503 + Retry-After).
     * 주의: 503은 "커밋되지 않았다"는 보증이 아니다. 커밋 응답을 받기 전에 연결이 끊기면 결과를 알 수 없다.
     * 쓰기 요청은 같은 Idempotency-Key로 다시 보내 결과를 확인한다(Stripe·AWS Builders' Library 방식).
     * Retry-After 1초는 앱 정책(복구 예상 시각이 아님).
     */
    @ExceptionHandler({
            RequestDeadlineExceededException.class,
            CannotCreateTransactionException.class,
            TransactionTimedOutException.class,
            DataAccessResourceFailureException.class,
            TransientDataAccessResourceException.class,
            PessimisticLockingFailureException.class,
            QueryTimeoutException.class
    })
    public ResponseEntity handleTemporarilyUnavailable(Exception e) {
        log.warn("Answering 503 (temporarily unavailable): {}", e.toString());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(BaseResponse.fail(BaseResponseStatus.TEMPORARILY_UNAVAILABLE));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity handleIllegalArgumentException(IllegalArgumentException e) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(BaseResponse.fail(BaseResponseStatus.REQUEST_ERROR));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity handleGeneralException(Exception e) {
        e.printStackTrace(); // ← 추가
        System.out.println("=== 예외 발생: " + e.getMessage()); // ← 추가
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(BaseResponse.fail(BaseResponseStatus.FAIL));
    }

    private int statusCodeMapper(int errorCode) {
        if (errorCode > 3000) {
            return 400;
        } else if (errorCode >= 5000) {
            return 500;
        }

        return 400;
    }

}