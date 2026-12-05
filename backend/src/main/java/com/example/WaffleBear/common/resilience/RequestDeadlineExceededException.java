package com.example.WaffleBear.common.resilience;

/** The request's deadline passed before a stage started, so the stage was not run. Mapped to 503. */
public class RequestDeadlineExceededException extends RuntimeException {

    private final String stage;

    public RequestDeadlineExceededException(String stage) {
        super("request deadline exceeded before " + stage);
        this.stage = stage;
    }

    public String getStage() {
        return stage;
    }
}
