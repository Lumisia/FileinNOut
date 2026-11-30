package com.example.WaffleBear.file.upload.session;

import com.example.WaffleBear.user.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UploadSessionRepository extends JpaRepository<UploadSession, Long> {

    Optional<UploadSession> findByUserIdxAndFinalObjectKey(Long userIdx, String finalObjectKey);

    /**
     * 상태를 from → to로 바꾼다. 다른 요청이 먼저 바꿨으면 0을 돌려준다.
     * 완료·취소·만료 정리가 같은 업로드를 두 번 처리하지 않게 하는 유일한 상태 변경 통로.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UploadSession s SET s.status = :to, s.updatedAt = :now WHERE s.id = :id AND s.status = :from")
    int transition(@Param("id") Long id,
                   @Param("from") UploadSessionStatus from,
                   @Param("to") UploadSessionStatus to,
                   @Param("now") LocalDateTime now);

    /**
     * 만료 정리 전용 상태 변경: 기한이 지난 PENDING만 EXPIRED로. 목록을 읽은 뒤 URL을 새로 받아
     * 기한이 늘어난 세션은 바꾸지 않는다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UploadSession s SET s.status = com.example.WaffleBear.file.upload.session.UploadSessionStatus.EXPIRED, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status = com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING AND s.expiresAt < :now")
    int expire(@Param("id") Long id, @Param("now") LocalDateTime now);

    /**
     * 사용자 행을 잠근다 (SELECT ... FOR UPDATE). 같은 사용자의 업로드 시작을 줄 세워서, 용량·개수 확인과
     * 세션(예약) 저장 사이에 다른 시작 요청이 끼어들지 못하게 한다. 잠금은 트랜잭션이 끝날 때 풀린다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.idx = :userIdx")
    Optional<User> lockUser(@Param("userIdx") Long userIdx);

    /** 진행 중(아직 만료 전) 업로드가 잡아 둔 용량 — 사용자별. excludeId 세션은 빼고 (없으면 0) */
    @Query("SELECT COALESCE(SUM(s.fileSize), 0) FROM UploadSession s "
            + "WHERE s.userIdx = :userIdx AND s.id <> :excludeId AND s.status IN (com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING, com.example.WaffleBear.file.upload.session.UploadSessionStatus.COMPLETING) AND s.expiresAt > :now")
    Long sumReservedBytes(@Param("userIdx") Long userIdx, @Param("now") LocalDateTime now, @Param("excludeId") Long excludeId);

    /** 진행 중(아직 만료 전) 업로드 개수 — 사용자별 (무료 요금제 파일 개수 제한) */
    @Query("SELECT COUNT(s) FROM UploadSession s WHERE s.userIdx = :userIdx AND s.status IN (com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING, com.example.WaffleBear.file.upload.session.UploadSessionStatus.COMPLETING) AND s.expiresAt > :now")
    long countActive(@Param("userIdx") Long userIdx, @Param("now") LocalDateTime now);

    /** 진행 중 업로드가 잡아 둔 용량 — 전체 (관리자 통계) */
    @Query("SELECT COALESCE(SUM(s.fileSize), 0) FROM UploadSession s "
            + "WHERE s.status IN (com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING, com.example.WaffleBear.file.upload.session.UploadSessionStatus.COMPLETING) AND s.expiresAt > :now")
    Long sumAllReservedBytes(@Param("now") LocalDateTime now);

    /**
     * 조각 URL을 다시 받을 때 세션 만료를 늘린다. 아직 기한 안의 PENDING만: 기한이 지나 예약 합계에서
     * 빠진 세션을 되살려 용량 확인을 건너뛰지 못하게.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UploadSession s SET s.expiresAt = :expiresAt, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status = com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING AND s.expiresAt > :now")
    int extend(@Param("id") Long id, @Param("expiresAt") LocalDateTime expiresAt, @Param("now") LocalDateTime now);

    List<UploadSession> findTop100ByStatusAndExpiresAtBefore(UploadSessionStatus status, LocalDateTime now);
}
