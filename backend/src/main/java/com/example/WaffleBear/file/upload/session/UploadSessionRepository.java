package com.example.WaffleBear.file.upload.session;

import org.springframework.data.jpa.repository.JpaRepository;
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

    /** 진행 중(아직 만료 전) 업로드가 잡아 둔 용량 — 사용자별 */
    @Query("SELECT COALESCE(SUM(s.fileSize), 0) FROM UploadSession s "
            + "WHERE s.userIdx = :userIdx AND s.status IN (com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING, com.example.WaffleBear.file.upload.session.UploadSessionStatus.COMPLETING) AND s.expiresAt > :now")
    Long sumReservedBytes(@Param("userIdx") Long userIdx, @Param("now") LocalDateTime now);

    /** 진행 중 업로드가 잡아 둔 용량 — 전체 (관리자 통계) */
    @Query("SELECT COALESCE(SUM(s.fileSize), 0) FROM UploadSession s "
            + "WHERE s.status IN (com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING, com.example.WaffleBear.file.upload.session.UploadSessionStatus.COMPLETING) AND s.expiresAt > :now")
    Long sumAllReservedBytes(@Param("now") LocalDateTime now);

    /** 조각 URL을 다시 받을 때 세션 만료를 늘린다 (PENDING일 때만) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UploadSession s SET s.expiresAt = :expiresAt, s.updatedAt = :now WHERE s.id = :id AND s.status = com.example.WaffleBear.file.upload.session.UploadSessionStatus.PENDING")
    int extend(@Param("id") Long id, @Param("expiresAt") LocalDateTime expiresAt, @Param("now") LocalDateTime now);

    List<UploadSession> findTop100ByStatusAndExpiresAtBefore(UploadSessionStatus status, LocalDateTime now);
}
