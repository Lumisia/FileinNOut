package com.example.WaffleBear.file.upload.session;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** JPQL이 실제로 실행되는지(앱 시작 시 검사에서 막히지 않는지)와 상태 전이 규칙을 메모리 DB로 확인한다. */
@DataJpaTest
@TestPropertySource(properties = {
        // 기본 내장 DB로 바꾸지 않고 아래 주소를 쓴다 (H2에서 user는 예약어라 NON_KEYWORDS 필요. MariaDB는 상관없음)
        "spring.test.database.replace=none",
        "spring.datasource.url=jdbc:h2:mem:upload;MODE=MariaDB;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=USER",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        // application.yml이 MariaDB 방언을 고정해 두어서 테스트에서는 H2 방언으로 바꾼다
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class UploadSessionRepositoryTest {

    @Autowired
    UploadSessionRepository repository;

    private UploadSession save(Long userIdx, String key, long size, UploadSessionStatus status, LocalDateTime expiresAt) {
        return repository.saveAndFlush(UploadSession.builder()
                .userIdx(userIdx)
                .finalObjectKey(key)
                .storageProvider("minio")
                .bucket("fileinnout-cloud")
                .uploadId("upload-" + key)
                .fileSize(size)
                .partCount(1)
                .partSize(size)
                .contentType("application/octet-stream")
                .status(status)
                .expiresAt(expiresAt)
                .build());
    }

    @Test
    void transitionSucceedsOnlyOnceFromExpectedStatus() {
        LocalDateTime now = LocalDateTime.now();
        UploadSession session = save(1L, "1/a.bin", 10, UploadSessionStatus.PENDING, now.plusMinutes(30));

        assertThat(repository.transition(session.getId(), UploadSessionStatus.PENDING, UploadSessionStatus.COMPLETING, now)).isEqualTo(1);
        assertThat(repository.transition(session.getId(), UploadSessionStatus.PENDING, UploadSessionStatus.ABORTED, now)).isZero();
        assertThat(repository.findById(session.getId()).orElseThrow().getStatus()).isEqualTo(UploadSessionStatus.COMPLETING);
    }

    @Test
    void reservedBytesCountOnlyActiveUnexpiredSessionsOfUser() {
        LocalDateTime now = LocalDateTime.now();
        save(1L, "1/pending.bin", 100, UploadSessionStatus.PENDING, now.plusMinutes(30));
        save(1L, "1/completing.bin", 20, UploadSessionStatus.COMPLETING, now.plusMinutes(30));
        save(1L, "1/expired.bin", 1000, UploadSessionStatus.PENDING, now.minusMinutes(1));
        save(1L, "1/done.bin", 5000, UploadSessionStatus.COMPLETED, now.plusMinutes(30));
        save(2L, "2/other.bin", 7, UploadSessionStatus.PENDING, now.plusMinutes(30));

        assertThat(repository.sumReservedBytes(1L, now, 0L)).isEqualTo(120L);
        assertThat(repository.sumReservedBytes(3L, now, 0L)).isZero();
        assertThat(repository.countActive(1L, now)).isEqualTo(2L);
        assertThat(repository.sumAllReservedBytes(now)).isEqualTo(127L);
    }

    @Test
    void reservedBytesExcludeGivenSessionById() {
        LocalDateTime now = LocalDateTime.now();
        UploadSession mine = save(1L, "1/mine.bin", 100, UploadSessionStatus.COMPLETING, now.plusMinutes(30));
        save(1L, "1/other.bin", 30, UploadSessionStatus.PENDING, now.plusMinutes(30));
        UploadSession expired = save(1L, "1/expired.bin", 1000, UploadSessionStatus.COMPLETING, now.minusMinutes(1));

        assertThat(repository.sumReservedBytes(1L, now, mine.getId())).isEqualTo(30L);
        // 이미 기한으로 빠진 세션을 빼도 다른 예약은 그대로 센다
        assertThat(repository.sumReservedBytes(1L, now, expired.getId())).isEqualTo(130L);
    }

    @Test
    void expireOnlyWhenStillPastDeadline() {
        LocalDateTime now = LocalDateTime.now();
        UploadSession stale = save(1L, "1/stale.bin", 1, UploadSessionStatus.PENDING, now.minusMinutes(1));
        UploadSession extended = save(1L, "1/extended.bin", 1, UploadSessionStatus.PENDING, now.plusMinutes(30));
        UploadSession done = save(1L, "1/done.bin", 1, UploadSessionStatus.COMPLETED, now.minusMinutes(1));

        assertThat(repository.expire(stale.getId(), now)).isEqualTo(1);
        assertThat(repository.expire(extended.getId(), now)).isZero();
        assertThat(repository.expire(done.getId(), now)).isZero();
        assertThat(repository.findById(stale.getId()).orElseThrow().getStatus()).isEqualTo(UploadSessionStatus.EXPIRED);
        assertThat(repository.findById(extended.getId()).orElseThrow().getStatus()).isEqualTo(UploadSessionStatus.PENDING);
    }

    @Test
    void lockUserQueryRuns() {
        // SELECT ... FOR UPDATE 쿼리가 실제로 실행되는지 (없는 사용자는 빈 값)
        assertThat(repository.lockUser(987654L)).isEmpty();
    }

    @Test
    void extendRefusesSessionPastDeadline() {
        LocalDateTime now = LocalDateTime.now();
        UploadSession lapsed = save(1L, "1/lapsed.bin", 1, UploadSessionStatus.PENDING, now.minusSeconds(1));

        assertThat(repository.extend(lapsed.getId(), now.plusMinutes(40), now)).isZero();
    }

    @Test
    void extendOnlyPendingSession() {
        LocalDateTime now = LocalDateTime.now();
        UploadSession pending = save(1L, "1/p.bin", 1, UploadSessionStatus.PENDING, now.plusMinutes(1));
        UploadSession aborted = save(1L, "1/a.bin", 1, UploadSessionStatus.ABORTED, now.plusMinutes(1));

        assertThat(repository.extend(pending.getId(), now.plusMinutes(40), now)).isEqualTo(1);
        assertThat(repository.extend(aborted.getId(), now.plusMinutes(40), now)).isZero();
        assertThat(repository.findById(pending.getId()).orElseThrow().getExpiresAt()).isAfter(now.plusMinutes(30));
    }

    @Test
    void findsExpiredPendingSessions() {
        LocalDateTime now = LocalDateTime.now();
        save(1L, "1/old.bin", 1, UploadSessionStatus.PENDING, now.minusMinutes(5));
        save(1L, "1/fresh.bin", 1, UploadSessionStatus.PENDING, now.plusMinutes(5));
        save(1L, "1/old-done.bin", 1, UploadSessionStatus.COMPLETED, now.minusMinutes(5));

        assertThat(repository.findTop100ByStatusAndExpiresAtBefore(UploadSessionStatus.PENDING, now))
                .extracting(UploadSession::getFinalObjectKey)
                .containsExactly("1/old.bin");
    }

    @Test
    void findsByUserAndKey() {
        LocalDateTime now = LocalDateTime.now();
        save(1L, "1/mine.bin", 1, UploadSessionStatus.PENDING, now.plusMinutes(5));

        assertThat(repository.findByUserIdxAndFinalObjectKey(1L, "1/mine.bin")).isPresent();
        assertThat(repository.findByUserIdxAndFinalObjectKey(2L, "1/mine.bin")).isEmpty();
    }
}
