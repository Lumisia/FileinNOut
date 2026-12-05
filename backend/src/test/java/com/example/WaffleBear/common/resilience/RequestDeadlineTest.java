package com.example.WaffleBear.common.resilience;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 클라이언트 시간 제한 헤더 → 서버 기한 계산, 필터·인터셉터 동작. */
class RequestDeadlineTest {

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void budgetLeavesMarginButNeverLessThanHalf() {
        assertThat(RequestDeadlineFilter.serverBudgetMillis("5000", 1000)).isEqualTo(4000L);
        assertThat(RequestDeadlineFilter.serverBudgetMillis(" 15000 ", 1000)).isEqualTo(14000L);
        assertThat(RequestDeadlineFilter.serverBudgetMillis("1500", 1000)).isEqualTo(750L);
        assertThat(RequestDeadlineFilter.serverBudgetMillis("600000", 1000)).isEqualTo(599000L);
    }

    @Test
    void missingOrInvalidHeaderMeansNoDeadline() {
        assertThat(RequestDeadlineFilter.serverBudgetMillis(null, 1000)).isNull();
        assertThat(RequestDeadlineFilter.serverBudgetMillis("", 1000)).isNull();
        assertThat(RequestDeadlineFilter.serverBudgetMillis("abc", 1000)).isNull();
        assertThat(RequestDeadlineFilter.serverBudgetMillis("0", 1000)).isNull();
        assertThat(RequestDeadlineFilter.serverBudgetMillis("-5", 1000)).isNull();
        assertThat(RequestDeadlineFilter.serverBudgetMillis("3600001", 1000)).isNull();
    }

    @Test
    void filterStoresDeadlineOnlyWhenHeaderPresent() throws Exception {
        RequestDeadlineFilter filter = new RequestDeadlineFilter(1000);

        MockHttpServletRequest withHeader = new MockHttpServletRequest("POST", "/file/folder");
        withHeader.addHeader(RequestDeadlineFilter.HEADER, "5000");
        filter.doFilter(withHeader, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(RequestDeadline.of(withHeader)).isPresent();
        assertThat(RequestDeadline.of(withHeader).get().remainingMillis()).isBetween(3000L, 4000L);

        MockHttpServletRequest withoutHeader = new MockHttpServletRequest("POST", "/file/folder");
        filter.doFilter(withoutHeader, new MockHttpServletResponse(), new MockFilterChain());
        assertThat(RequestDeadline.of(withoutHeader)).isEmpty();
    }

    @Test
    void interceptorRejectsExpiredRequestAndPassesOthers() {
        RequestDeadlineInterceptor interceptor = new RequestDeadlineInterceptor();

        MockHttpServletRequest expired = new MockHttpServletRequest();
        expired.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(0));
        assertThatThrownBy(() -> interceptor.preHandle(expired, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(RequestDeadlineExceededException.class);

        MockHttpServletRequest live = new MockHttpServletRequest();
        live.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(10_000));
        assertThat(interceptor.preHandle(live, new MockHttpServletResponse(), new Object())).isTrue();

        assertThat(interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), new Object())).isTrue();
    }

    @Test
    void checkCurrentUsesTheBoundRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(0));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThatThrownBy(() -> RequestDeadline.checkCurrent("before-write"))
                .isInstanceOf(RequestDeadlineExceededException.class);

        RequestContextHolder.resetRequestAttributes();
        RequestDeadline.checkCurrent("no request bound: nothing to check");
    }
}
