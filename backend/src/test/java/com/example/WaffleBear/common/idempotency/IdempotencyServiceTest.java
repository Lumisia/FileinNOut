package com.example.WaffleBear.common.idempotency;

import com.example.WaffleBear.common.exception.ApiStatusException;
import com.example.WaffleBear.common.model.BaseResponseStatus;
import com.example.WaffleBear.common.resilience.RequestDeadline;
import com.example.WaffleBear.common.resilience.RequestDeadlineExceededException;
import com.example.WaffleBear.file.dto.FileCommonDto;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 멱등 키 규칙을 실제 SQL(H2, MariaDB 모드)로 확인한다. 각 단계가 자기 거래를 열고 커밋해야 하므로
 * 테스트 메서드 전체를 거래로 감싸지 않는다(NOT_SUPPORTED).
 * IGNORECASE=TRUE: 운영 스키마 기본 정렬 규칙(utf8mb4_unicode_ci)처럼 문자열 비교에서 대소문자를 무시하게 한다.
 * 한계: H2는 MariaDB의 잠금·Hibernate 세션 동작을 그대로 재현하지 않는다 (MariaDB 11.4 동시성 시험은 별도).
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = {
        "spring.test.database.replace=none",
        "spring.datasource.url=jdbc:h2:mem:idempotency;MODE=MariaDB;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER;IGNORECASE=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class IdempotencyServiceTest {

    private static final String OPERATION = "file.folder.create";
    private static final Long USER = 7L;

    @Autowired
    IdempotencyRecordRepository repository;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Autowired
    javax.sql.DataSource dataSource;

    IdempotencyService service;
    AtomicInteger executions;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        JsonMapper objectMapper = JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
        service = new IdempotencyService(repository, transactionManager,
                new org.springframework.jdbc.core.JdbcTemplate(dataSource), objectMapper,
                Duration.ofSeconds(60), Clock.systemDefaultZone());
        executions = new AtomicInteger();
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private Supplier<FileCommonDto.FileListItemRes> createFolder(String name) {
        return () -> {
            int n = executions.incrementAndGet();
            return FileCommonDto.FileListItemRes.builder()
                    .idx(100L + n).fileOriginName(name).nodeType("FOLDER").parentId(null)
                    .uploadDate(LocalDateTime.of(2026, 12, 5, 1, 47, 55)).build();
        };
    }

    private IdempotencyService.Result<FileCommonDto.FileListItemRes> run(String key, String payload) {
        return service.execute(USER, OPERATION, key, payload, FileCommonDto.FileListItemRes.class, createFolder(payload));
    }

    private static HttpStatus statusOf(Throwable t) {
        return ((ApiStatusException) t).getHttpStatus();
    }

    @Test
    void sameKeyReplaysTheFirstResponseWithoutRunningAgain() {
        String key = UUID.randomUUID().toString();

        var first = run(key, "reports");
        var second = run(key, "reports");

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(executions).hasValue(1);
        assertThat(second.body()).usingRecursiveComparison().isEqualTo(first.body());
        assertThat(repository.findSnapshot(USER, OPERATION, key)).get()
                .extracting(IdempotencySnapshot::status).isEqualTo(IdempotencyRecord.Status.COMPLETED);
    }

    @Test
    void differentKeysAreDifferentRequests() {
        run(UUID.randomUUID().toString(), "reports");
        run(UUID.randomUUID().toString(), "reports");
        assertThat(executions).hasValue(2);
    }

    @Test
    void sameKeyWithDifferentPayloadIs422() {
        String key = UUID.randomUUID().toString();
        run(key, "reports");

        assertThatThrownBy(() -> run(key, "photos"))
                .isInstanceOf(ApiStatusException.class)
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY))
                .satisfies(t -> assertThat(((ApiStatusException) t).getStatus())
                        .isEqualTo(BaseResponseStatus.IDEMPOTENCY_KEY_REUSED));
        assertThat(executions).hasValue(1);
    }

    @Test
    void requestStillRunningElsewhereIs409() throws Exception {
        String key = UUID.randomUUID().toString();
        CountDownLatch insideAction = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);

        CompletableFuture<IdempotencyService.Result<FileCommonDto.FileListItemRes>> slow = CompletableFuture.supplyAsync(() ->
                service.execute(USER, OPERATION, key, "reports", FileCommonDto.FileListItemRes.class, () -> {
                    insideAction.countDown();
                    await(finish);
                    return createFolder("reports").get();
                }));
        assertThat(insideAction.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> run(key, "reports"))
                .isInstanceOf(ApiStatusException.class)
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.CONFLICT));

        finish.countDown();
        assertThat(slow.get(5, TimeUnit.SECONDS).replayed()).isFalse();
        assertThat(run(key, "reports").replayed()).isTrue();
        assertThat(executions).hasValue(1);
    }

    @Test
    void abandonedClaimIsTakenOverAfterTheLease() {
        String key = UUID.randomUUID().toString();
        String payloadHash = IdempotencyService.sha256(OPERATION + "\n" + "reports");
        repository.saveAndFlush(IdempotencyRecord.inProgress(USER, OPERATION, key, payloadHash,
                UUID.randomUUID().toString(), LocalDateTime.now().minusSeconds(61)));

        var result = run(key, "reports");

        assertThat(result.replayed()).isFalse();
        assertThat(executions).hasValue(1);
        assertThat(repository.findSnapshot(USER, OPERATION, key)).get()
                .extracting(IdempotencySnapshot::status).isEqualTo(IdempotencyRecord.Status.COMPLETED);
    }

    @Test
    void claimInsideTheLeaseIsNotTakenOver() {
        String key = UUID.randomUUID().toString();
        String payloadHash = IdempotencyService.sha256(OPERATION + "\n" + "reports");
        repository.saveAndFlush(IdempotencyRecord.inProgress(USER, OPERATION, key, payloadHash,
                UUID.randomUUID().toString(), LocalDateTime.now().minusSeconds(5)));

        assertThatThrownBy(() -> run(key, "reports"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.CONFLICT));
        assertThat(executions).hasValue(0);
    }

    @Test
    void failedAttemptReleasesTheKeyAndRollsBackItsWrite() {
        String key = UUID.randomUUID().toString();
        String businessKey = "business-" + UUID.randomUUID();

        assertThatThrownBy(() -> service.execute(USER, OPERATION, key, "reports", FileCommonDto.FileListItemRes.class, () -> {
            // 업무 쓰기 흉내: 같은 거래 안에서 행 하나를 쓴 뒤 실패한다
            repository.saveAndFlush(IdempotencyRecord.inProgress(99L, "business", businessKey, "h",
                    UUID.randomUUID().toString(), LocalDateTime.now()));
            throw new IllegalStateException("storage failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(repository.findSnapshot(USER, OPERATION, key)).isEmpty();
        assertThat(repository.findSnapshot(99L, "business", businessKey)).isEmpty();

        assertThat(run(key, "reports").replayed()).isFalse();
        assertThat(executions).hasValue(1);
    }

    @Test
    void expiredDeadlineStopsBeforeTheWriteAndFreesTheKey() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(0));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        String key = UUID.randomUUID().toString();

        assertThatThrownBy(() -> run(key, "reports")).isInstanceOf(RequestDeadlineExceededException.class);

        assertThat(executions).hasValue(0);
        assertThat(repository.findSnapshot(USER, OPERATION, key)).isEmpty();
    }

    @Test
    void invalidKeyIs400() {
        assertThatThrownBy(() -> run("has space", "reports"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> run("x".repeat(129), "reports"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(executions).hasValue(0);
    }

    @Test
    void worksWithTheRequestScopedEntityManagerOfOpenInView() {
        // 운영 설정(open-in-view)처럼 요청 하나에 EntityManager 하나를 묶어 둔 채 같은 흐름을 돌린다
        EntityManager em = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(em));
        try {
            String key = UUID.randomUUID().toString();
            var first = run(key, "reports");
            var replay = run(key, "reports");
            assertThatThrownBy(() -> run(key, "photos"))
                    .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));

            assertThat(first.replayed()).isFalse();
            assertThat(replay.replayed()).isTrue();
            assertThat(executions).hasValue(1);
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            EntityManagerFactoryUtils.closeEntityManager(em);
        }
    }

    /** 키는 대소문자를 구분한다. 대소문자 무시 정렬 규칙에서도 "Abc"와 "abc"는 다른 요청이다. */
    @Test
    void keysDifferingOnlyInCaseAreDifferentRequests() {
        var upper = run("Key-ABC", "reports");
        var lower = run("key-abc", "reports");

        assertThat(upper.replayed()).isFalse();
        assertThat(lower.replayed()).isFalse();
        assertThat(executions).hasValue(2);
        // 이 시험 DB가 정말 대소문자를 무시하는지: 원문 키 열로 비교하면 두 행이 같은 값으로 잡힌다
        // (예전처럼 원문 키에 유일키를 걸었다면 두 번째 요청이 첫 요청과 충돌했을 것)
        assertThat(new org.springframework.jdbc.core.JdbcTemplate(dataSource).queryForObject(
                "select count(*) from idempotency_record where idempotency_key = 'KEY-ABC'", Integer.class)).isEqualTo(2);
    }

    /** IETF 초안 -09의 sf-string 형식("...")과 따옴표 없는 형식(Stripe)은 같은 키다. 빈 값은 400. */
    @Test
    void quotedAndBareKeysAreTheSameKeyAndEmptyIs400() {
        String key = UUID.randomUUID().toString();
        assertThat(run(key, "reports").replayed()).isFalse();
        assertThat(run("\"" + key + "\"", "reports").replayed()).isTrue();
        assertThat(executions).hasValue(1);

        for (String bad : new String[]{"", "  ", "\"\"", "\"a b\""}) {
            assertThatThrownBy(() -> run(bad, "reports")).as("'%s'", bad)
                    .satisfies(t -> assertThat(statusOf(t)).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        assertThat(executions).hasValue(1);
    }

    /** 지문은 형식을 보존한다. 폴더 이름 "null"과 값 없음이 같은 지문이면 다른 요청에 옛 응답을 재생한다. */
    @Test
    void fingerprintKeepsTypes() {
        assertThat(service.fingerprint("null", null)).isNotEqualTo(service.fingerprint(null, null));
        assertThat(service.fingerprint("a", 3L)).isNotEqualTo(service.fingerprint("a", "3"));
        assertThat(service.fingerprint("a\u0000b", null)).isNotEqualTo(service.fingerprint("a", "b"));
    }

    /**
     * 남은 기한 → 거래 시간 상한(초): 올림 + 1초 (Hibernate가 남은 시간을 초 단위로 내려서, 1초 상한은 첫 문장부터
     * "transaction timeout expired"가 난다 — 12-05 이 테스트에서 확인). 기한이 없으면 기본값(-1 = 상한 없음).
     */
    @Test
    void transactionTimeoutFollowsTheRemainingDeadline() {
        assertThat(IdempotencyService.transactionTimeoutSeconds(null)).isEqualTo(-1);
        assertThat(IdempotencyService.transactionTimeoutSeconds(-5L)).isEqualTo(2);
        assertThat(IdempotencyService.transactionTimeoutSeconds(1L)).isEqualTo(2);
        assertThat(IdempotencyService.transactionTimeoutSeconds(1000L)).isEqualTo(2);
        assertThat(IdempotencyService.transactionTimeoutSeconds(1001L)).isEqualTo(3);
        assertThat(IdempotencyService.transactionTimeoutSeconds(4000L)).isEqualTo(5);
    }

    /** 짧은 기한(1초 미만)이 남은 요청도 정상 처리되고, 실패한 선점은 기한이 지나도 반환된다. */
    @Test
    void shortDeadlineStillWorksAndReleaseIgnoresTheDeadline() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RequestDeadline.ATTRIBUTE, RequestDeadline.after(800));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertThat(run(UUID.randomUUID().toString(), "reports").replayed()).isFalse();

        String key = UUID.randomUUID().toString();
        assertThatThrownBy(() -> service.execute(USER, OPERATION, key, "reports", FileCommonDto.FileListItemRes.class, () -> {
            sleepMillis(900);   // 기한(800 ms)을 넘긴 뒤 실패
            throw new IllegalStateException("storage failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(repository.findSnapshot(USER, OPERATION, key)).as("claim released after the deadline").isEmpty();
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 같은 새 키로 동시에 들어온 첫 요청들 (요청마다 open-in-view EntityManager): 업무는 한 번만 실행되고,
     * 나머지는 409(처리 중) 또는 재생. 선점 경합은 JDBC INSERT의 유일키가 가른다.
     */
    @Test
    void concurrentFirstRequestsWithTheSameKeyRunOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        int threads = 8;
        java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(threads);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        try {
            java.util.List<java.util.concurrent.Future<String>> outcomes = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                outcomes.add(pool.submit(() -> {
                    EntityManager em = entityManagerFactory.createEntityManager();
                    TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(em));
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        return run(key, "reports").replayed() ? "replayed" : "ran";
                    } catch (ApiStatusException e) {
                        return String.valueOf(e.getHttpStatus().value());
                    } finally {
                        TransactionSynchronizationManager.unbindResource(entityManagerFactory);
                        EntityManagerFactoryUtils.closeEntityManager(em);
                    }
                }));
            }
            java.util.List<String> results = new java.util.ArrayList<>();
            for (var outcome : outcomes) {
                results.add(outcome.get(20, TimeUnit.SECONDS));
            }
            assertThat(results).isSubsetOf("ran", "replayed", "409");
            assertThat(results.stream().filter("ran"::equals).count()).isEqualTo(1);
            assertThat(executions).hasValue(1);
            assertThat(repository.findSnapshot(USER, OPERATION, key)).get()
                    .extracting(IdempotencySnapshot::status).isEqualTo(IdempotencyRecord.Status.COMPLETED);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cleanupDeletesOnlyExpiredRecords() {
        repository.saveAndFlush(IdempotencyRecord.inProgress(USER, OPERATION, "old", "h", "t1", LocalDateTime.now().minusHours(25)));
        repository.saveAndFlush(IdempotencyRecord.inProgress(USER, OPERATION, "new", "h", "t2", LocalDateTime.now().minusHours(1)));

        new IdempotencyCleanupScheduler(repository, 24).deleteExpired();

        assertThat(repository.findSnapshot(USER, OPERATION, "old")).isEmpty();
        assertThat(repository.findSnapshot(USER, OPERATION, "new")).isPresent();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test latch timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
