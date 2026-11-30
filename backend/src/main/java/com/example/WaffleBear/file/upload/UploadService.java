package com.example.WaffleBear.file.upload;

import com.example.WaffleBear.administrator.StorageAnalyticsService;
import com.example.WaffleBear.administrator.storage.DataTransferSource;
import com.example.WaffleBear.administrator.storage.DataTransferStatus;
import com.example.WaffleBear.common.exception.BaseException;
import com.example.WaffleBear.common.model.BaseResponseStatus;
import com.example.WaffleBear.config.MinioProperties;
import com.example.WaffleBear.config.StorageTarget;
import com.example.WaffleBear.file.FileUpDownloadRepository;
import com.example.WaffleBear.file.model.FileInfo;
import com.example.WaffleBear.file.model.FileNodeType;
import com.example.WaffleBear.file.service.StoragePlanService;
import com.example.WaffleBear.file.upload.dto.UploadDto;
import com.example.WaffleBear.file.upload.session.UploadSession;
import com.example.WaffleBear.file.upload.session.UploadSessionRepository;
import com.example.WaffleBear.file.upload.session.UploadSessionStatus;
import com.example.WaffleBear.file.upload.storage.ETags;
import com.example.WaffleBear.file.upload.storage.StorageUnavailableException;
import com.example.WaffleBear.file.upload.storage.UploadStorageGateway;
import com.example.WaffleBear.file.upload.storage.UploadStorageGateway.UploadedPart;
import io.minio.ComposeObjectArgs;
import io.minio.ComposeSource;
import io.minio.MinioClient;
import io.minio.RemoveObjectsArgs;
import io.minio.Result;
import io.minio.StatObjectArgs;
import io.minio.messages.DeleteObject;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.LongConsumer;

/**
 * 드라이브 업로드.
 * <p>
 * 업로드 한 건마다 {@link UploadSession}(DB)을 만든다. 파일은 S3 기본 multipart로 올린다
 * (100MiB 이하는 조각 1개, 그보다 크면 80MiB 조각, 조각마다 presigned UploadPart URL). 완료할 때 실제 조각이
 * 계획(번호·크기)과 브라우저가 받은 ETag와 같은지 확인한 뒤 저장소에서 조립한다. 빈 파일만 단일 PUT. 세션은 시작한 저장소를 기억해서
 * MinIO → R2 전환 중에 걸친 업로드도 같은 저장소에서 끝난다.
 * <p>
 * 세션이 없는 완료·취소 요청은 이 변경 전에 시작된 업로드(임시 조각 + composeObject)로 보고 옛 방식으로 처리한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadService {

    private static final long RESERVATION_GRACE_SECONDS = 5L * 60L;
    private static final int HEAD_ATTEMPTS = 3;
    /** 예약 합계에서 뺄 세션이 없을 때 (세션 번호는 1부터) */
    private static final long NO_SESSION = 0L;

    private final FileUpDownloadRepository fileUpDownloadRepository;
    private final MinioClient minioClient;
    private final MinioProperties minioProperties;
    private final StoragePlanService storagePlanService;
    private final UploadFolderService uploadFolderService;
    private final StorageAnalyticsService storageAnalyticsService;
    private final UploadSessionRepository uploadSessionRepository;
    private final UploadStorageGateway uploadStorageGateway;
    private final PlatformTransactionManager transactionManager;

    /** 크기 조회를 다시 시도하기 전 기다리는 방법 (테스트에서 바꿔 끼움) */
    LongConsumer pauser = UploadService::sleepQuietly;

    // ────────────────────────── 시작 ──────────────────────────

    @Transactional
    public List<UploadDto.ChunkRes> init(Long userIdx, List<UploadDto.InitReq> requests) {
        validateUser(userIdx);

        if (requests == null || requests.isEmpty()) {
            throw BaseException.from(BaseResponseStatus.FILE_EMPTY);
        }

        // 요금제의 한 번에 올릴 수 있는 개수·파일 크기·총 용량 확인
        StoragePlanService.StorageQuota storageQuota = storagePlanService.resolveQuota(userIdx);
        if (requests.size() > storageQuota.maxUploadCount()) {
            throw BaseException.from(BaseResponseStatus.FILE_COUNT_WRONG);
        }

        long requiredBytes = 0L;
        for (UploadDto.InitReq request : requests) {
            validate(request, storageQuota.maxUploadFileBytes());
            requiredBytes += Math.max(0L, request.getFileSize() == null ? 0L : request.getFileSize());
        }

        // 같은 사용자의 시작 요청은 사용자 행 잠금으로 줄 세운다 (서버가 여러 대여도 같음).
        // 잠금은 이 트랜잭션이 끝날 때 풀리므로, 다음 요청은 여기서 만든 세션(예약)까지 보고 확인한다
        uploadSessionRepository.lockUser(userIdx);
        ensureWithinStoredFileCount(userIdx, storageQuota, requests.size());
        ensureWithinStorageQuota(userIdx, requiredBytes, null);

        StorageTarget target = minioProperties.currentTarget();
        Duration ttl = Duration.ofSeconds(minioProperties.getPresignedUrlExpirySeconds());
        List<UploadDto.ChunkRes> responses = new ArrayList<>();
        List<UploadSession> started = new ArrayList<>();
        try {
            for (UploadDto.InitReq request : requests) {
                UploadSession session = startSession(userIdx, request, target);
                started.add(session);
                responses.addAll(buildChunkResponses(session, request, target, ttl, null));
            }
        } catch (RuntimeException e) {
            // DB는 롤백되지만 저장소에 만든 multipart는 남으므로 직접 취소
            started.forEach(session -> abortQuietly(target, session));
            throw e;
        }
        return responses;
    }

    private UploadSession startSession(Long userIdx, UploadDto.InitReq request, StorageTarget target) {
        String fileOriginName = normalizeOriginName(request.getFileOriginName());
        String fileFormat = normalizeFormat(request.getFileFormat(), fileOriginName);
        String contentType = normalizeContentType(request.getContentType());
        long fileSize = Math.max(0L, request.getFileSize() == null ? 0L : request.getFileSize());
        PartPlan plan = PartPlan.of(fileSize);
        String finalObjectKey = userIdx + "/" + UUID.randomUUID() + "." + fileFormat;

        // 조각이 하나여도 multipart로 연다. 완료·취소하면 업로드 번호가 사라져 받은 URL로 더는 쓸 수 없다
        // (단일 PUT URL은 만료 전까지 완료된 파일을 덮어쓰거나 취소 뒤 파일을 다시 만들 수 있음).
        // 빈 파일만 단일 PUT이고, 그 URL은 크기 0이 서명에 들어가 다른 크기로 쓸 수 없다
        String uploadId = fileSize > 0L
                ? uploadStorageGateway.createMultipartUpload(target, finalObjectKey, contentType)
                : null;

        LocalDateTime now = LocalDateTime.now();
        return uploadSessionRepository.save(UploadSession.builder()
                .userIdx(userIdx)
                .finalObjectKey(finalObjectKey)
                .storageProvider(target.provider())
                .bucket(target.bucket())
                .uploadId(uploadId)
                .fileSize(fileSize)
                .partCount(plan.partCount())
                .partSize(plan.partSize())
                .contentType(contentType)
                .status(UploadSessionStatus.PENDING)
                .expiresAt(sessionExpiry(now))
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private List<UploadDto.ChunkRes> buildChunkResponses(
            UploadSession session,
            UploadDto.InitReq request,
            StorageTarget target,
            Duration ttl,
            List<Integer> onlyParts
    ) {
        PartPlan plan = planOf(session);
        String key = session.getFinalObjectKey();
        String fileOriginName = request != null ? normalizeOriginName(request.getFileOriginName()) : null;
        List<Integer> partNumbers = onlyParts != null ? onlyParts : allParts(plan);

        List<UploadDto.ChunkRes> responses = new ArrayList<>();
        for (int partNumber : partNumbers) {
            String url = session.multipart()
                    ? uploadStorageGateway.presignUploadPart(target, key, session.getUploadId(), partNumber, ttl)
                    : uploadStorageGateway.presignPut(target, key, session.getFileSize(), ttl);
            responses.add(UploadDto.ChunkRes.builder()
                    .fileOriginName(fileOriginName)
                    .fileSaveName(extractFileSaveName(key))
                    .fileFormat(extractFormat(key))
                    .fileSize(session.getFileSize())
                    .contentType(session.getContentType())
                    .parentId(request != null ? normalizeParentId(request.getParentId()) : null)
                    .relativePath(fileOriginName != null ? normalizeRelativePath(request.getRelativePath(), fileOriginName) : null)
                    .lastModified(request != null ? normalizeLastModified(request.getLastModified()) : null)
                    .presignedUploadUrl(url)
                    .presignedUrlExpiresIn((int) ttl.getSeconds())
                    .objectKey(key)
                    .finalObjectKey(key)
                    .partitionIndex(partNumber)
                    .partitionCount(plan.partCount())
                    .partitioned(plan.multipart())
                    .uploaded(false)
                    .partOffset(plan.offsetOf(partNumber))
                    .partSize(plan.sizeOf(partNumber))
                    .build());
        }
        return responses;
    }

    // ────────────────────────── 조각 URL 다시 받기 ──────────────────────────

    /** 오래 걸리는 업로드가 조각 URL 만료 전에 새 URL을 받는다. 세션 만료도 같이 늘린다. */
    @Transactional
    public List<UploadDto.ChunkRes> refreshPartUrls(Long userIdx, UploadDto.RefreshPartUrlsReq request) {
        validateUser(userIdx);
        if (request == null) {
            throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
        }
        String key = normalizeOwnedObjectKey(userIdx, request.getFinalObjectKey());
        UploadSession session = uploadSessionRepository.findByUserIdxAndFinalObjectKey(userIdx, key)
                .filter(found -> found.getStatus() == UploadSessionStatus.PENDING)
                .orElseThrow(() -> BaseException.from(BaseResponseStatus.UPLOAD_SESSION_NOT_FOUND));

        PartPlan plan = planOf(session);
        List<Integer> partNumbers = request.getPartNumbers() == null || request.getPartNumbers().isEmpty()
                ? allParts(plan)
                : request.getPartNumbers().stream().distinct().toList();
        for (Integer partNumber : partNumbers) {
            if (partNumber == null || partNumber < 1 || partNumber > plan.partCount()) {
                throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        if (uploadSessionRepository.extend(session.getId(), sessionExpiry(now), now) == 0) {
            throw BaseException.from(BaseResponseStatus.UPLOAD_SESSION_NOT_FOUND);
        }
        StorageTarget target = minioProperties.target(session.getStorageProvider());
        Duration ttl = Duration.ofSeconds(minioProperties.getPresignedUrlExpirySeconds());
        return buildChunkResponses(session, null, target, ttl, partNumbers);
    }

    // ────────────────────────── 완료 ──────────────────────────

    @Transactional
    public UploadDto.CompleteRes complete(Long userIdx, UploadDto.CompleteReq request) {
        validateUser(userIdx);
        validateCompleteRequest(request);

        String finalObjectKey = normalizeOwnedObjectKey(userIdx, request.getFinalObjectKey());
        Optional<UploadSession> found = uploadSessionRepository.findByUserIdxAndFinalObjectKey(userIdx, finalObjectKey);
        if (found.isEmpty()) {
            // TODO(remove after native multipart rollout): 이 변경 전에 시작된 업로드
            return completeLegacy(userIdx, request);
        }

        UploadSession session = found.get();
        if (uploadSessionRepository.transition(session.getId(), UploadSessionStatus.PENDING,
                UploadSessionStatus.COMPLETING, LocalDateTime.now()) == 0) {
            return completedOrReject(userIdx, session);
        }

        try {
            // 지난 시도에서 파일 행은 저장(별도 트랜잭션)됐는데 그 뒤에 실패한 경우: 용량을 다시 매기지 않고 상태만 맞춘다
            Optional<FileInfo> alreadySaved = fileUpDownloadRepository.findByUser_IdxAndFileSavePath(userIdx, finalObjectKey);
            if (alreadySaved.isPresent()) {
                uploadSessionRepository.transition(session.getId(), UploadSessionStatus.COMPLETING,
                        UploadSessionStatus.COMPLETED, LocalDateTime.now());
                return completeResponse(alreadySaved.get(), finalObjectKey);
            }

            StorageTarget target = minioProperties.target(session.getStorageProvider());
            if (session.multipart()) {
                assembleParts(target, session, request.getParts());
            }

            long actualSize = readSizeWithRetry(target, finalObjectKey);
            if (actualSize != session.getFileSize()) {
                log.warn("upload size mismatch key={} planned={} actual={}", finalObjectKey, session.getFileSize(), actualSize);
                throw BaseException.from(BaseResponseStatus.UPLOAD_PART_MISMATCH);
            }

            String fileOriginName = normalizeOriginName(request.getFileOriginName());
            String fileFormat = normalizeFormat(request.getFileFormat(), fileOriginName);
            // 이 업로드가 잡아 둔 용량은 빼고 실제 크기로 다시 확인
            ensureWithinStorageQuota(userIdx, actualSize, session.getId());

            FileInfo saved = uploadFolderService.saveCompletedUpload(
                    userIdx, request, fileOriginName, fileFormat, actualSize, finalObjectKey);
            uploadSessionRepository.transition(session.getId(), UploadSessionStatus.COMPLETING,
                    UploadSessionStatus.COMPLETED, LocalDateTime.now());
            storageAnalyticsService.recordIngress(userIdx, DataTransferSource.DRIVE_UPLOAD,
                    DataTransferStatus.COMPLETED, actualSize, finalObjectKey, fileOriginName);

            return UploadDto.CompleteRes.builder()
                    .idx(saved != null ? saved.getIdx() : null)
                    .fileOriginName(fileOriginName)
                    .fileSaveName(extractFileSaveName(finalObjectKey))
                    .fileFormat(fileFormat)
                    .finalObjectKey(finalObjectKey)
                    .build();
        } catch (RuntimeException e) {
            // 만료 전이면 같은 완료 요청을 다시 보낼 수 있게 되돌린다 (트랜잭션 롤백과 같은 결과)
            uploadSessionRepository.transition(session.getId(), UploadSessionStatus.COMPLETING,
                    UploadSessionStatus.PENDING, LocalDateTime.now());
            if (e instanceof StorageUnavailableException) {
                log.warn("upload complete storage failure key={}", finalObjectKey, e);
                throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
            }
            throw e;
        }
    }

    /** 실제 조각이 계획과 브라우저가 받은 ETag와 같은지 확인하고 저장소에서 조립한다 */
    private void assembleParts(StorageTarget target, UploadSession session, List<UploadDto.PartETag> clientParts) {
        String key = session.getFinalObjectKey();
        OptionalLong existing = uploadStorageGateway.headSize(target, key);
        if (existing.isPresent() && existing.getAsLong() == session.getFileSize()) {
            // 지난 시도에서 조립은 끝났는데 DB 저장 전에 실패한 경우
            return;
        }

        PartPlan plan = planOf(session);
        List<UploadedPart> listed = uploadStorageGateway.listParts(target, key, session.getUploadId());
        if (listed.size() != plan.partCount()) {
            throw mismatch(key, "part count " + listed.size() + " != " + plan.partCount());
        }
        for (int index = 0; index < listed.size(); index++) {
            UploadedPart part = listed.get(index);
            int expectedNumber = index + 1;
            if (part.partNumber() != expectedNumber || part.size() != plan.sizeOf(expectedNumber)) {
                throw mismatch(key, "part " + part.partNumber() + " size " + part.size());
            }
        }

        Map<Integer, String> clientETags = clientETags(key, clientParts, plan.partCount());
        for (UploadedPart part : listed) {
            String clientETag = clientETags.get(part.partNumber());
            // 화면이 ETag를 못 읽은 조각은 저장소 목록 값을 쓴다 (CORS 노출 설정 반영 전 등)
            if (clientETag != null && !clientETag.isBlank() && !ETags.same(clientETag, part.eTag())) {
                throw mismatch(key, "etag of part " + part.partNumber());
            }
        }
        uploadStorageGateway.completeMultipartUpload(target, key, session.getUploadId(), listed);
    }

    private Map<Integer, String> clientETags(String key, List<UploadDto.PartETag> clientParts, int partCount) {
        Map<Integer, String> eTags = new HashMap<>();
        if (clientParts == null) {
            return eTags;
        }
        for (UploadDto.PartETag part : clientParts) {
            Integer number = part == null ? null : part.getPartNumber();
            if (number == null || number < 1 || number > partCount || eTags.containsKey(number)) {
                throw mismatch(key, "client part " + number);
            }
            eTags.put(number, part.getEtag());
        }
        return eTags;
    }

    private BaseException mismatch(String key, String reason) {
        log.warn("upload part mismatch key={} reason={}", key, reason);
        return BaseException.from(BaseResponseStatus.UPLOAD_PART_MISMATCH);
    }

    /** 크기를 못 읽으면 클라이언트 값으로 대신하지 않고 다시 읽는다 */
    private long readSizeWithRetry(StorageTarget target, String key) {
        for (int attempt = 1; attempt <= HEAD_ATTEMPTS; attempt++) {
            try {
                OptionalLong size = uploadStorageGateway.headSize(target, key);
                if (size.isPresent()) {
                    return size.getAsLong();
                }
            } catch (StorageUnavailableException e) {
                log.warn("head failed key={} attempt={}", key, attempt);
            }
            if (attempt < HEAD_ATTEMPTS) {
                pauser.accept(1000L * attempt);
            }
        }
        throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
    }

    /**
     * 다른 요청이 먼저 상태를 바꾼 경우: 이미 완료됐으면 같은 결과를 돌려준다.
     * 동시에 온 완료 요청은 앞 요청이 끝날 때까지 상태 변경에서 기다린다. 이 트랜잭션은 그보다 먼저
     * 읽은 시점(REPEATABLE READ)을 보고 있으므로, 새 트랜잭션에서 커밋된 상태와 파일 행을 다시 읽는다.
     */
    private UploadDto.CompleteRes completedOrReject(Long userIdx, UploadSession session) {
        TransactionTemplate fresh = new TransactionTemplate(transactionManager);
        fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        fresh.setReadOnly(true);
        Optional<UploadDto.CompleteRes> completed = fresh.execute(status -> {
            UploadSessionStatus current = uploadSessionRepository.findById(session.getId())
                    .map(UploadSession::getStatus)
                    .orElse(null);
            if (current == UploadSessionStatus.COMPLETING) {
                throw BaseException.from(BaseResponseStatus.UPLOAD_IN_PROGRESS);
            }
            if (current != UploadSessionStatus.COMPLETED) {
                return Optional.empty();
            }
            return fileUpDownloadRepository.findByUser_IdxAndFileSavePath(userIdx, session.getFinalObjectKey())
                    .map(entity -> completeResponse(entity, session.getFinalObjectKey()));
        });
        return completed == null || completed.isEmpty()
                ? rejectNotFound()
                : completed.get();
    }

    private UploadDto.CompleteRes rejectNotFound() {
        throw BaseException.from(BaseResponseStatus.UPLOAD_SESSION_NOT_FOUND);
    }

    private static UploadDto.CompleteRes completeResponse(FileInfo entity, String finalObjectKey) {
        return UploadDto.CompleteRes.builder()
                .idx(entity.getIdx())
                .fileOriginName(entity.getFileOriginName())
                .fileSaveName(entity.getFileSaveName())
                .fileFormat(entity.getFileFormat())
                .finalObjectKey(finalObjectKey)
                .build();
    }

    // ────────────────────────── 취소·만료 ──────────────────────────

    @Transactional
    public UploadDto.ActionRes abort(Long userIdx, UploadDto.AbortReq request) {
        validateUser(userIdx);
        if (request == null || request.getFinalObjectKey() == null || request.getFinalObjectKey().isBlank()) {
            return actionResult(0);
        }

        String finalObjectKey = normalizeOwnedObjectKey(userIdx, request.getFinalObjectKey());
        Optional<UploadSession> found = uploadSessionRepository.findByUserIdxAndFinalObjectKey(userIdx, finalObjectKey);
        if (found.isEmpty()) {
            // TODO(remove after native multipart rollout): 이 변경 전에 시작된 업로드
            return abortLegacy(userIdx, request, finalObjectKey);
        }

        UploadSession session = found.get();
        // 이미 완료(또는 완료 중)된 업로드는 지우지 않는다 — 늦게 도착한 취소가 파일을 지우는 일을 막음
        if (uploadSessionRepository.transition(session.getId(), UploadSessionStatus.PENDING,
                UploadSessionStatus.ABORTED, LocalDateTime.now()) == 0) {
            return actionResult(0);
        }

        StorageTarget target = minioProperties.target(session.getStorageProvider());
        recordAbortedBytes(userIdx, target, session);
        cleanupStorage(target, session);
        return actionResult(1);
    }

    /** 만료된 진행 중 업로드를 정리한다 (스케줄러·관리자 통계에서 호출) */
    @Transactional
    public int expireStaleSessions() {
        LocalDateTime now = LocalDateTime.now();
        int expired = 0;
        for (UploadSession session : uploadSessionRepository.findTop100ByStatusAndExpiresAtBefore(UploadSessionStatus.PENDING, now)) {
            // 목록을 읽은 뒤 URL을 새로 받아 기한이 늘어난 세션은 건너뛴다 (expire가 기한도 다시 확인)
            if (uploadSessionRepository.expire(session.getId(), now) == 0) {
                continue;
            }
            expired += 1;
            cleanupStorage(minioProperties.target(session.getStorageProvider()), session);
        }
        return expired;
    }

    public long getPendingReservedBytes() {
        Long reserved = uploadSessionRepository.sumAllReservedBytes(LocalDateTime.now());
        return Math.max(0L, reserved == null ? 0L : reserved);
    }

    /**
     * 취소·만료된 업로드의 저장소 흔적을 지운다. multipart는 업로드를 취소하고, 조립까지 끝났는데 그 뒤
     * 완료가 실패한 경우를 위해 최종 객체도 지운다. 파일 행이 가리키는 객체는 지우지 않는다.
     * 실패하면 로그만 남긴다: 저장소의 미완료 업로드 자동 정리(MinIO·R2)가 남은 조각을 치운다.
     */
    private void cleanupStorage(StorageTarget target, UploadSession session) {
        String key = session.getFinalObjectKey();
        try {
            if (session.multipart()) {
                uploadStorageGateway.abortMultipartUpload(target, key, session.getUploadId());
            }
            if (fileUpDownloadRepository.findByUser_IdxAndFileSavePath(session.getUserIdx(), key).isEmpty()) {
                uploadStorageGateway.deleteObject(target, key);
            }
        } catch (RuntimeException e) {
            log.warn("upload cleanup failed key={}", key, e);
        }
    }

    private void abortQuietly(StorageTarget target, UploadSession session) {
        if (session != null && session.multipart()) {
            try {
                uploadStorageGateway.abortMultipartUpload(target, session.getFinalObjectKey(), session.getUploadId());
            } catch (RuntimeException e) {
                log.warn("abort after failed init key={}", session.getFinalObjectKey(), e);
            }
        }
    }

    private void recordAbortedBytes(Long userIdx, StorageTarget target, UploadSession session) {
        long uploadedBytes = 0L;
        try {
            if (session.multipart()) {
                uploadedBytes = uploadStorageGateway.listParts(target, session.getFinalObjectKey(), session.getUploadId())
                        .stream().mapToLong(UploadedPart::size).sum();
            } else {
                uploadedBytes = uploadStorageGateway.headSize(target, session.getFinalObjectKey()).orElse(0L);
            }
        } catch (RuntimeException e) {
            log.debug("aborted bytes unknown key={}", session.getFinalObjectKey());
        }
        if (uploadedBytes > 0L) {
            storageAnalyticsService.recordIngress(userIdx, DataTransferSource.DRIVE_UPLOAD,
                    DataTransferStatus.ABORTED, uploadedBytes, session.getFinalObjectKey(), "aborted-upload");
        }
    }

    private UploadDto.ActionRes actionResult(int affected) {
        return UploadDto.ActionRes.builder()
                .action("abort-upload")
                .affectedCount(affected)
                .build();
    }

    // ────────────────────────── 옛 방식 (임시 조각 + composeObject) ──────────────────────────
    // TODO(remove after native multipart rollout): 배포 시점에 이미 진행 중이던 업로드만 처리한다.

    private UploadDto.CompleteRes completeLegacy(Long userIdx, UploadDto.CompleteReq request) {
        String fileOriginName = normalizeOriginName(request.getFileOriginName());
        String fileFormat = normalizeFormat(request.getFileFormat(), fileOriginName);
        String finalObjectKey = normalizeOwnedObjectKey(userIdx, request.getFinalObjectKey());
        List<String> requestedKeys = request.getChunkObjectKeys() == null ? List.of() : request.getChunkObjectKeys().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .toList();
        List<String> chunkObjectKeys = legacyChunkKeys(userIdx, requestedKeys);
        if (chunkObjectKeys.size() != requestedKeys.size()) {
            // 임시 조각이 아닌 키가 섞이면 빼고 합치지 않고 요청 전체를 거절한다 (조각이 빠진 파일이 성공 처리되지 않게)
            throw mismatch(finalObjectKey, "legacy chunk keys outside tmp");
        }

        Optional<FileInfo> existing = fileUpDownloadRepository.findByUser_IdxAndFileSavePath(userIdx, finalObjectKey);
        if (existing.isPresent()) {
            return completeResponse(existing.get(), finalObjectKey);
        }

        if (chunkObjectKeys.isEmpty()) {
            ensureUploadedObjectExists(finalObjectKey);
        } else {
            ensureAllUploaded(chunkObjectKeys);
            if (!objectExists(finalObjectKey)) {
                composeFinalObject(finalObjectKey, chunkObjectKeys);
            }
            ensureUploadedObjectExists(finalObjectKey);
        }

        long actualFileSize = legacyStatSize(finalObjectKey);
        if (actualFileSize <= 0L) {
            // 옛 코드는 여기서 클라이언트 크기로 대신했다. 이제는 다시 시도하게 한다
            throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
        }
        ensureWithinStorageQuota(userIdx, actualFileSize, null);

        FileInfo saved = uploadFolderService.saveCompletedUpload(
                userIdx, request, fileOriginName, fileFormat, actualFileSize, finalObjectKey);
        deleteLegacyObjects(chunkObjectKeys);
        storageAnalyticsService.recordIngress(userIdx, DataTransferSource.DRIVE_UPLOAD,
                DataTransferStatus.COMPLETED, actualFileSize, finalObjectKey, fileOriginName);

        return UploadDto.CompleteRes.builder()
                .idx(saved != null ? saved.getIdx() : null)
                .fileOriginName(fileOriginName)
                .fileSaveName(extractFileSaveName(finalObjectKey))
                .fileFormat(fileFormat)
                .finalObjectKey(finalObjectKey)
                .build();
    }

    private UploadDto.ActionRes abortLegacy(Long userIdx, UploadDto.AbortReq request, String finalObjectKey) {
        List<String> cleanupTargets = new ArrayList<>();
        if (fileUpDownloadRepository.findByUser_IdxAndFileSavePath(userIdx, finalObjectKey).isEmpty()) {
            cleanupTargets.add(finalObjectKey);
        }
        cleanupTargets.addAll(legacyChunkKeys(userIdx, request.getChunkObjectKeys()));
        List<String> targets = cleanupTargets.stream().distinct().toList();

        long uploadedBytes = targets.stream().mapToLong(this::legacyStatSize).sum();
        if (uploadedBytes > 0L) {
            storageAnalyticsService.recordIngress(userIdx, DataTransferSource.DRIVE_UPLOAD,
                    DataTransferStatus.ABORTED, uploadedBytes, finalObjectKey, "aborted-upload");
        }
        deleteLegacyObjects(targets);
        return actionResult(targets.size());
    }

    /**
     * 옛 방식의 조각 키는 그 사용자의 임시 조각(userIdx/tmp/...)만 받는다.
     * 예전에는 사용자 폴더 안의 아무 키나 받아서, 완료·취소 요청 하나로 이미 저장된 파일의 객체를
     * 합치거나 지울 수 있었다(DB에는 남고 실제 파일만 사라짐).
     */
    static List<String> legacyChunkKeys(Long userIdx, List<String> objectKeys) {
        if (objectKeys == null) {
            return List.of();
        }
        String tmpPrefix = userIdx + "/tmp/";
        return objectKeys.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> value.startsWith(tmpPrefix) && !value.contains(".."))
                .distinct()
                .toList();
    }

    private boolean objectExists(String objectKey) {
        try {
            minioClient.statObject(StatObjectArgs.builder()
                    .bucket(minioProperties.getBucket_cloud())
                    .object(objectKey)
                    .build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void ensureUploadedObjectExists(String objectKey) {
        if (!objectExists(objectKey)) {
            throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
        }
    }

    private void ensureAllUploaded(List<String> chunkObjectKeys) {
        if (chunkObjectKeys.stream().anyMatch(objectKey -> !objectExists(objectKey))) {
            throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
        }
    }

    private void composeFinalObject(String finalObjectKey, List<String> chunkObjectKeys) {
        try {
            List<ComposeSource> sources = chunkObjectKeys.stream()
                    .map(objectKey -> ComposeSource.builder()
                            .bucket(minioProperties.getBucket_cloud())
                            .object(objectKey)
                            .build())
                    .toList();
            minioClient.composeObject(ComposeObjectArgs.builder()
                    .bucket(minioProperties.getBucket_cloud())
                    .object(finalObjectKey)
                    .sources(sources)
                    .build());
        } catch (Exception e) {
            throw BaseException.from(BaseResponseStatus.FILE_UPLOADURL_FAIL);
        }
    }

    private void deleteLegacyObjects(List<String> objectKeys) {
        if (objectKeys == null || objectKeys.isEmpty()) {
            return;
        }
        try {
            Iterable<Result<io.minio.messages.DeleteError>> results = minioClient.removeObjects(
                    RemoveObjectsArgs.builder()
                            .bucket(minioProperties.getBucket_cloud())
                            .objects(objectKeys.stream().map(DeleteObject::new).toList())
                            .build());
            for (Result<io.minio.messages.DeleteError> result : results) {
                result.get();
            }
        } catch (Exception e) {
            log.warn("legacy upload cleanup failed keys={}", objectKeys.size(), e);
        }
    }

    private long legacyStatSize(String objectKey) {
        try {
            return Math.max(0L, minioClient.statObject(StatObjectArgs.builder()
                    .bucket(minioProperties.getBucket_cloud())
                    .object(objectKey)
                    .build()).size());
        } catch (Exception exception) {
            return 0L;
        }
    }

    // ────────────────────────── 공통 검증 ──────────────────────────

    private void validateUser(Long userIdx) {
        if (userIdx == null || userIdx <= 0) {
            throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
        }
    }

    // 각각 파일에 대해 정상적인지 검사. 하나라도 걸리면 업로드 종료
    private void validate(UploadDto.InitReq request, long maxUploadFileBytes) {
        if (request == null) {
            throw BaseException.from(BaseResponseStatus.FILE_EMPTY);
        }

        String originName = request.getFileOriginName();
        if (originName == null || originName.isBlank()) {
            throw BaseException.from(BaseResponseStatus.FILE_NAME_WRONG);
        }
        if (originName.length() > 100) {
            throw BaseException.from(BaseResponseStatus.FILE_NAME_LENGTH_WRONG);
        }
        // ..(상위 폴더), 슬래시, 역슬래시, 널 문자가 들어간 이름은 받지 않는다
        if (originName.contains("..") || originName.contains("/") || originName.contains("\\") || originName.contains("\u0000")) {
            throw BaseException.from(BaseResponseStatus.FILE_NAME_WRONG);
        }

        Long fileSize = request.getFileSize();
        if (fileSize != null && fileSize > maxUploadFileBytes) {
            throw BaseException.from(BaseResponseStatus.FILE_SIZE_WRONG);
        }
    }

    private void validateCompleteRequest(UploadDto.CompleteReq request) {
        if (request == null) {
            throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
        }
        if (request.getFileOriginName() == null || request.getFileOriginName().isBlank()) {
            throw BaseException.from(BaseResponseStatus.FILE_NAME_WRONG);
        }
        if (request.getFinalObjectKey() == null || request.getFinalObjectKey().isBlank()) {
            throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
        }
    }

    /**
     * 저장 용량(quota) 확인: 저장된 파일 + 진행 중 업로드가 잡아 둔 용량 + 이번에 추가될 용량.
     *
     * @param excludeReservedBytes 완료 중인 이 업로드가 잡아 둔 용량 (중복 계산하지 않게 뺀다)
     */
    /**
     * 저장된 파일 + 진행 중 업로드가 잡아 둔 용량 + 이번에 더할 크기가 요금제 용량을 넘는지 확인한다.
     * excludeSessionId: 완료 중인 업로드 자신의 예약 (실제 크기로 대신 센다). 만료돼 이미 합계에서 빠진
     * 예약을 크기로 빼면 다른 업로드의 예약까지 덜 세므로, 세션 번호로 뺀다.
     */
    private void ensureWithinStorageQuota(Long userIdx, long additionalBytes, Long excludeSessionId) {
        long quotaBytes = storagePlanService.resolveQuota(userIdx).totalQuotaBytes();
        long usedBytes = resolveUsedStorageBytes(userIdx);
        Long reserved = uploadSessionRepository.sumReservedBytes(userIdx, LocalDateTime.now(),
                excludeSessionId == null ? NO_SESSION : excludeSessionId);
        long reservedBytes = Math.max(0L, reserved == null ? 0L : reserved);

        if (quotaBytes > 0 && usedBytes + reservedBytes + Math.max(0L, additionalBytes) > quotaBytes) {
            throw BaseException.from(BaseResponseStatus.STORAGE_QUOTA_EXCEEDED);
        }
    }

    private long resolveUsedStorageBytes(Long userIdx) {
        Long usedBytes = fileUpDownloadRepository.sumStoredFileBytesByUser(userIdx, FileNodeType.FILE);
        return Math.max(0L, usedBytes == null ? 0L : usedBytes);
    }

    private void ensureWithinStoredFileCount(
            Long userIdx,
            StoragePlanService.StorageQuota storageQuota,
            long additionalFileCount
    ) {
        if (storageQuota == null || !"FREE".equalsIgnoreCase(storageQuota.planCode())) {
            return;
        }
        long maxFileCount = storageQuota.maxUploadCount();
        if (maxFileCount <= 0) {
            return;
        }
        // 아직 완료 안 된 업로드도 한 자리씩 차지한다 (완료 전에 시작을 여러 번 보내 개수 제한을 넘지 않게)
        long storedFileCount = resolveStoredFileCount(userIdx)
                + uploadSessionRepository.countActive(userIdx, LocalDateTime.now());
        if (storedFileCount + Math.max(0L, additionalFileCount) > maxFileCount) {
            throw BaseException.from(BaseResponseStatus.FILE_COUNT_WRONG);
        }
    }

    private long resolveStoredFileCount(Long userIdx) {
        Long storedFileCount = fileUpDownloadRepository.countStoredFilesByUser(userIdx, FileNodeType.FILE);
        return Math.max(0L, storedFileCount == null ? 0L : storedFileCount);
    }

    private LocalDateTime sessionExpiry(LocalDateTime now) {
        return now.plusSeconds(minioProperties.getPresignedUrlExpirySeconds() + RESERVATION_GRACE_SECONDS);
    }

    private static PartPlan planOf(UploadSession session) {
        return new PartPlan(session.getFileSize(), session.getPartCount(), session.getPartSize());
    }

    private static List<Integer> allParts(PartPlan plan) {
        List<Integer> parts = new ArrayList<>(plan.partCount());
        for (int partNumber = 1; partNumber <= plan.partCount(); partNumber++) {
            parts.add(partNumber);
        }
        return parts;
    }

    private String normalizeOriginName(String originName) {
        String normalized = originName == null ? "" : originName.trim();
        if (normalized.isEmpty()) {
            throw BaseException.from(BaseResponseStatus.FILE_NAME_WRONG);
        }
        return normalized;
    }

    private String normalizeFormat(String rawFormat, String originName) {
        String format = rawFormat;
        if (format == null || format.isBlank()) {
            int idx = originName.lastIndexOf('.');
            if (idx <= 0 || idx >= originName.length() - 1) {
                throw BaseException.from(BaseResponseStatus.FILE_FORMAT_NOTHING);
            }
            format = originName.substring(idx + 1);
        }

        format = format.trim();
        if (format.startsWith(".")) {
            format = format.substring(1);
        }
        if (format.isEmpty() || format.length() > 20 || !format.matches("^[A-Za-z0-9]+$")) {
            throw BaseException.from(BaseResponseStatus.FILE_FORMAT_WRONG);
        }
        return format.toLowerCase();
    }

    private String normalizeContentType(String contentType) {
        String normalized = contentType == null ? "" : contentType.trim();
        return normalized.isEmpty() ? "application/octet-stream" : normalized;
    }

    // 파일의 상대 경로를 정리 (역슬래시는 슬래시로)
    private String normalizeRelativePath(String relativePath, String fallbackFileName) {
        String normalized = relativePath == null ? "" : relativePath.trim();
        if (normalized.isEmpty()) {
            return fallbackFileName;
        }
        return normalized.replace("\\", "/");
    }

    private Long normalizeLastModified(Long lastModified) {
        if (lastModified == null || lastModified < 0) {
            return 0L;
        }
        return lastModified;
    }

    private Long normalizeParentId(Long parentId) {
        return parentId == null || parentId <= 0 ? null : parentId;
    }

    private String normalizeOwnedObjectKey(Long userIdx, String objectKey) {
        String normalized = objectKey == null ? "" : objectKey.trim();
        if (normalized.isEmpty() || !normalized.startsWith(userIdx + "/") || normalized.contains("..")) {
            throw BaseException.from(BaseResponseStatus.REQUEST_ERROR);
        }
        return normalized;
    }

    private String extractFileSaveName(String finalObjectKey) {
        int separatorIndex = finalObjectKey.lastIndexOf('/');
        if (separatorIndex < 0 || separatorIndex >= finalObjectKey.length() - 1) {
            return finalObjectKey;
        }
        return finalObjectKey.substring(separatorIndex + 1);
    }

    private String extractFormat(String finalObjectKey) {
        int dot = finalObjectKey.lastIndexOf('.');
        return dot < 0 ? null : finalObjectKey.substring(dot + 1);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
