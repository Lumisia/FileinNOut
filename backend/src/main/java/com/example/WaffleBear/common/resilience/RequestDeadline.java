package com.example.WaffleBear.common.resilience;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The time after which the server must not start new work for one request.
 *
 * <p>Google SRE "Addressing Cascading Failures": give every request a deadline, do not process a request
 * whose deadline has passed, and check the remaining deadline at each stage. The deadline comes from the
 * client's own timeout ({@link RequestDeadlineFilter}), so work that only finishes after the user gave up
 * is not started.
 */
public final class RequestDeadline {

    /** Request attribute that holds the deadline of the current request. */
    public static final String ATTRIBUTE = RequestDeadline.class.getName();

    private final long deadlineNanos;

    private RequestDeadline(long deadlineNanos) {
        this.deadlineNanos = deadlineNanos;
    }

    /** A deadline {@code budgetMillis} from now (monotonic clock). */
    public static RequestDeadline after(long budgetMillis) {
        return new RequestDeadline(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMillis));
    }

    public long remainingMillis() {
        return TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
    }

    public boolean isExpired() {
        return deadlineNanos - System.nanoTime() <= 0;
    }

    /** Throws {@link RequestDeadlineExceededException} if the deadline has passed. */
    public void check(String stage) {
        if (isExpired()) {
            throw new RequestDeadlineExceededException(stage);
        }
    }

    public static Optional<RequestDeadline> of(HttpServletRequest request) {
        Object value = request.getAttribute(ATTRIBUTE);
        return value instanceof RequestDeadline deadline ? Optional.of(deadline) : Optional.empty();
    }

    /** Deadline of the HTTP request on this thread; empty for requests without one and outside requests. */
    public static Optional<RequestDeadline> current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return Optional.empty();
        }
        Object value = attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return value instanceof RequestDeadline deadline ? Optional.of(deadline) : Optional.empty();
    }

    /** Checks the current request's deadline, if it has one. */
    public static void checkCurrent(String stage) {
        current().ifPresent(deadline -> deadline.check(stage));
    }
}
