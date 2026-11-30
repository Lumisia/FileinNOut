package com.example.WaffleBear.file.upload.session;

/**
 * 업로드 한 건의 상태. 상태는 {@link UploadSessionRepository#transition}의 조건부 UPDATE로만 바뀐다.
 * PENDING → COMPLETING → COMPLETED
 * PENDING → ABORTED (사용자 취소) / EXPIRED (시간 초과 정리)
 * COMPLETING → PENDING (완료 도중 실패 → 만료 전 다시 시도 가능)
 */
public enum UploadSessionStatus {
    PENDING,
    COMPLETING,
    COMPLETED,
    ABORTED,
    EXPIRED
}
