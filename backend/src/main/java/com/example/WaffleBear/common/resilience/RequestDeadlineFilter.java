package com.example.WaffleBear.common.resilience;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Turns the client's timeout into a server deadline before any other filter (and before the auth DB lookup).
 *
 * <p>The client sends its own timeout as a relative duration in {@value #HEADER}, the same idea as Envoy's
 * {@code x-envoy-expected-rq-timeout-ms} ("so that the upstream host ... can make decisions based on the
 * request timeout, e.g., early exit") and gRPC's {@code grpc-timeout}. A relative duration avoids comparing
 * clocks of different machines. Requests without the header get no deadline, because client timeouts differ
 * per call (5 s by default, 600 s for uploads) and the server cannot pick one value for all of them.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestDeadlineFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Timeout-Ms";

    /** Ignore absurd values instead of failing the request. */
    static final long MAX_CLIENT_TIMEOUT_MS = 3_600_000L;

    private final long marginMillis;

    public RequestDeadlineFilter(@Value("${app.request-deadline.margin-ms:1000}") long marginMillis) {
        this.marginMillis = Math.max(0L, marginMillis);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Long budget = serverBudgetMillis(request.getHeader(HEADER), marginMillis);
        if (budget != null) {
            request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(budget));
        }
        filterChain.doFilter(request, response);
    }

    /**
     * Server budget for a client timeout: leave {@code margin} for the network and the response, but never
     * less than half of the client timeout. Returns null when the header is missing or not a sane number.
     */
    static Long serverBudgetMillis(String headerValue, long marginMillis) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        long clientTimeout;
        try {
            clientTimeout = Long.parseLong(headerValue.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (clientTimeout <= 0 || clientTimeout > MAX_CLIENT_TIMEOUT_MS) {
            return null;
        }
        return Math.max(clientTimeout / 2, clientTimeout - marginMillis);
    }
}
