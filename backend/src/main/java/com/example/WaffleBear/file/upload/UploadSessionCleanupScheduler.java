package com.example.WaffleBear.file.upload;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 시간이 지난 진행 중 업로드를 10분마다 정리한다 (저장소의 미완료 multipart 취소).
 * 백엔드가 여러 대여도 상태 전이가 조건부 UPDATE라 같은 업로드를 두 번 정리하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadSessionCleanupScheduler {

    private final UploadService uploadService;

    @Scheduled(fixedDelay = 600_000L, initialDelay = 60_000L)
    public void expireStaleUploads() {
        try {
            int expired = uploadService.expireStaleSessions();
            if (expired > 0) {
                log.info("expired {} stale upload sessions", expired);
            }
        } catch (RuntimeException e) {
            log.warn("upload session cleanup failed", e);
        }
    }
}
