package com.example.WaffleBear.file.upload.session;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 진행 중인 업로드 한 건. 서버 메모리가 아니라 DB에 두어 재시작해도 사라지지 않는다.
 * 업로드를 시작한 저장소(storageProvider)를 기록해 끝날 때까지 같은 저장소로 처리한다.
 */
@Entity
@Table(
        name = "upload_session",
        uniqueConstraints = @UniqueConstraint(name = "uk_upload_session_final_key", columnNames = "final_object_key"),
        indexes = {
                @Index(name = "idx_upload_session_user_status", columnList = "user_idx, status"),
                @Index(name = "idx_upload_session_status_expires", columnList = "status, expires_at")
        }
)
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UploadSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_idx", nullable = false)
    private Long userIdx;

    @Column(name = "final_object_key", nullable = false, length = 512)
    private String finalObjectKey;

    /** minio 또는 s3 — 시작할 때의 STORAGE_PROVIDER */
    @Column(name = "storage_provider", nullable = false, length = 16)
    private String storageProvider;

    @Column(nullable = false)
    private String bucket;

    /** multipart면 저장소가 준 uploadId, 한 번에 올리는 파일이면 null */
    @Column(name = "upload_id", length = 1024)
    private String uploadId;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(name = "part_count", nullable = false)
    private Integer partCount;

    @Column(name = "part_size", nullable = false)
    private Long partSize;

    @Column(name = "content_type")
    private String contentType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private UploadSessionStatus status;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public boolean multipart() {
        return uploadId != null && !uploadId.isBlank();
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = UploadSessionStatus.PENDING;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
