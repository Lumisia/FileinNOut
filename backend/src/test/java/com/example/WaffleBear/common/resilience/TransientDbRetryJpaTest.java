package com.example.WaffleBear.common.resilience;

import com.example.WaffleBear.common.idempotency.IdempotencyRecordRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3 사건 1 재현: 풀이 "DB 쪽에서 이미 끊긴 연결"을 내주면 거래 시작(setAutoCommit)에서 실패한다.
 * 재시도가 새 연결을 받는지는 그 요청이 EntityManager를 계속 붙잡고 있는지(open-in-view)에 달렸다.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = {
        "spring.test.database.replace=none",
        "spring.datasource.url=jdbc:h2:mem:retry;MODE=MariaDB;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class TransientDbRetryJpaTest {

    @Autowired
    IdempotencyRecordRepository repository;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Autowired
    DataSource dataSource;

    @AfterEach
    void disarm() {
        breakable().breakNextConnection.set(false);
    }

    private BreakableDataSource breakable() {
        return (BreakableDataSource) dataSource;
    }

    @Test
    void outsideOpenInViewTheRetryGetsAFreshConnection() {
        // JwtFilter 상황: 요청에 묶인 EntityManager가 없어 시도마다 새 EntityManager가 열리고 닫힌다
        TransientDbRetry retry = new TransientDbRetry();
        AtomicInteger attempts = new AtomicInteger();
        breakable().breakNextConnection.set(true);
        int brokenBefore = breakable().brokenHandedOut.get();

        var result = retry.call(() -> {
            attempts.incrementAndGet();
            return repository.findById(1L);
        });

        assertThat(result).isEmpty();
        assertThat(attempts).hasValue(2);
        assertThat(breakable().brokenHandedOut.get() - brokenBefore).isEqualTo(1);
    }

    @Test
    void insideOpenInViewTheRetryReusesTheBrokenConnection() {
        // 컨트롤러 안 상황: open-in-view가 요청 내내 같은 EntityManager(같은 연결)를 묶어 둔다
        EntityManager em = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(em));
        try {
            TransientDbRetry retry = new TransientDbRetry();
            AtomicInteger attempts = new AtomicInteger();
            breakable().breakNextConnection.set(true);
            int brokenBefore = breakable().brokenHandedOut.get();

            assertThatThrownBy(() -> retry.call(() -> {
                attempts.incrementAndGet();
                return repository.findById(1L);
            })).isInstanceOf(CannotCreateTransactionException.class);

            assertThat(attempts).hasValue(2);
            // 두 번째 시도도 같은 끊긴 연결로 실패했다: 새 연결을 받지 않았다
            assertThat(breakable().brokenHandedOut.get() - brokenBefore).isEqualTo(1);
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            EntityManagerFactoryUtils.closeEntityManager(em);
        }
    }

    @TestConfiguration
    static class BreakableDataSourceConfig {
        @Bean
        static BeanPostProcessor breakableDataSourcePostProcessor() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    return bean instanceof DataSource ds && !(bean instanceof BreakableDataSource)
                            ? new BreakableDataSource(ds) : bean;
                }
            };
        }
    }

    /** 무장하면 다음에 내주는 연결 하나를 "서버가 닫은 소켓"처럼 만든다(MariaDB 드라이버: 소켓 오류 뒤 모든 호출 실패). */
    static class BreakableDataSource extends DelegatingDataSource {
        private static final Set<String> STILL_WORKING = Set.of(
                "close", "isClosed", "unwrap", "isWrapperFor", "getAutoCommit", "isReadOnly",
                "getWarnings", "clearWarnings", "hashCode", "equals", "toString");

        final AtomicBoolean breakNextConnection = new AtomicBoolean(false);
        final AtomicInteger brokenHandedOut = new AtomicInteger();

        BreakableDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection real = super.getConnection();
            if (!breakNextConnection.compareAndSet(true, false)) {
                return real;
            }
            brokenHandedOut.incrementAndGet();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("isValid")) {
                            return false;
                        }
                        if (!STILL_WORKING.contains(method.getName())) {
                            throw new SQLNonTransientConnectionException("(test) Socket error", "08000");
                        }
                        try {
                            return method.invoke(real, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }
    }
}
