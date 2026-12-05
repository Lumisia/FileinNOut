package com.example.WaffleBear.common.exception;

import com.example.WaffleBear.common.model.BaseResponseStatus;
import org.springframework.http.HttpStatus;

/**
 * A {@link BaseException} that carries its own HTTP status. The generic handler maps every BaseException code
 * to 400, but 409, 422 and 503 have specific meanings for clients (IETF Idempotency-Key draft §2.7, retry later).
 */
public class ApiStatusException extends BaseException {

    private final HttpStatus httpStatus;

    public ApiStatusException(HttpStatus httpStatus, BaseResponseStatus status) {
        super(status);
        this.httpStatus = httpStatus;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
