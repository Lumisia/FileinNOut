package com.example.WaffleBear.config.Filter;

import com.example.WaffleBear.common.resilience.TransientDbRetry;
import com.example.WaffleBear.user.repository.UserRepository;
import com.example.WaffleBear.utils.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 인증 단계 사용자 조회가 DB 문제로 실패할 때: 한 번 재시도, 그래도 안 되면 500이 아닌 503. */
class JwtFilterDbFailureTest {

    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final JwtFilter filter = new JwtFilter(jwtUtil, userRepository, new TransientDbRetry());

    private MockHttpServletRequest authorizedRequest() {
        when(jwtUtil.isExpired("t")).thenReturn(false);
        when(jwtUtil.getCategory("t")).thenReturn("access");
        when(jwtUtil.getUserIdx("t")).thenReturn(1L);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/file/folder");
        request.setServletPath("/file/folder");
        request.addHeader("Authorization", "Bearer t");
        return request;
    }

    @Test
    void deadPooledConnectionIsRetriedOnce() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(userRepository.findById(1L))
                .thenThrow(new CannotCreateTransactionException("begin",
                        new org.hibernate.TransactionException("JDBC begin transaction failed: ",
                                new SQLNonTransientConnectionException("Socket error", "08000"))))
                .thenReturn(Optional.empty());
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        verify(userRepository, times(2)).findById(1L);
        // 두 번째 조회가 돌아왔으므로 DB 오류가 아니라 원래 규칙(없는 사용자 → 403)으로 끝난다
        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void poolTimeoutIsAnswered503NotRetried() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(userRepository.findById(1L)).thenThrow(new CannotCreateTransactionException("pool",
                new SQLTransientConnectionException("HikariPool-1 - Connection is not available", "08001")));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        verify(userRepository, times(1)).findById(1L);
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Retry-After")).isEqualTo("1");
        assertThat(chain.getRequest()).as("request must not reach the controller").isNull();
    }

    /** 일시 장애가 아닌 DB 오류(SQL 문법·스키마)는 503으로 감추지 않는다. 다시 해도 같은 결과다. */
    @Test
    void permanentDbErrorIsNotDisguisedAs503() {
        MockHttpServletRequest request = authorizedRequest();
        when(userRepository.findById(1L)).thenThrow(new org.springframework.jdbc.BadSqlGrammarException(
                "select", "select * from users", new java.sql.SQLSyntaxErrorException("Unknown column", "42S22")));
        MockHttpServletResponse response = new MockHttpServletResponse();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> filter.doFilter(request, response, new MockFilterChain()))
                .isInstanceOf(org.springframework.jdbc.BadSqlGrammarException.class);
        verify(userRepository, times(1)).findById(1L);
    }

    /** 잠금 대기 시간 초과·교착(1205·1213)은 DB가 거래를 되돌린 일시 장애 → 503. */
    @Test
    void lockTimeoutIsAnswered503() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(userRepository.findById(1L)).thenThrow(new org.springframework.dao.CannotAcquireLockException("lock wait"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(503);
    }
}
