package com.example.WaffleBear.common.resilience;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Stage check before any controller runs. A request that spent its whole deadline waiting in the filters
 * (for example for a DB connection during the auth lookup) is answered with 503 instead of being processed
 * after the user has already given up. Checked only at the start: long handlers such as downloads are not cut.
 */
@Component
public class RequestDeadlineInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        RequestDeadline.of(request).ifPresent(deadline -> deadline.check("handler"));
        return true;
    }
}
