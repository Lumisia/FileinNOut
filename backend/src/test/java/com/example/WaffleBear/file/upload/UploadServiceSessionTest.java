package com.example.WaffleBear.file.upload;

import com.example.WaffleBear.administrator.StorageAnalyticsService;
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
import com.example.WaffleBear.file.upload.storage.StorageUnavailableException;
import com.example.WaffleBear.file.upload.storage.UploadStorageGateway;
import com.example.WaffleBear.file.upload.storage.UploadStorageGateway.UploadedPart;
import io.minio.MinioClient;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UploadServiceSessionTest {

    private static final long MIB = 1024L * 1024L;
    private static final Long USER = 10L;
    private static final String KEY = "10/f.bin";

    @Mock FileUpDownloadRepository fileUpDownloadRepository;
    @Mock MinioClient minioClient;
    @Mock StoragePlanService storagePlanService;
    @Mock UploadFolderService uploadFolderService;
    @Mock StorageAnalyticsService storageAnalyticsService;
    @Mock UploadSessionRepository sessions;
    @Mock UploadStorageGateway gateway;
    @Mock PlatformTransactionManager transactionManager;

    MinioProperties properties;
    UploadService service;

    @BeforeEach
    void setUp() {
        properties = new MinioProperties();
        properties.setProvider("minio");
        properties.setEndpoint("http://minio:9000");
        properties.setPublicEndpoint("https://minio.fileinnout.com");
        properties.setAccessKey("minio-user");
        properties.setSecretKey("minio-secret");
        properties.setBucket_cloud("fileinnout-cloud");
        properties.setRegion("ap-northeast-2");
        properties.setS3Endpoint("https://acct.r2.cloudflarestorage.com");
        properties.setS3AccessKey("r2-key");
        properties.setS3SecretKey("r2-secret");
        properties.setS3BucketCloud("fileinnout-cloud");
        properties.setS3Region("auto");
        properties.setPresignedUrlExpirySeconds(1800);

        service = new UploadService(fileUpDownloadRepository, minioClient, properties, storagePlanService,
                uploadFolderService, storageAnalyticsService, sessions, gateway, transactionManager);
        service.pauser = millis -> { };

        when(storagePlanService.resolveQuota(USER)).thenReturn(new StoragePlanService.StorageQuota(
                "PREMIUM", "PREMIUM", "PREMIUM", 100L * 1024 * MIB, 0L, 100L * 1024 * MIB,
                true, true, 20L * 1024 * MIB, 300));
        when(fileUpDownloadRepository.sumStoredFileBytesByUser(USER, FileNodeType.FILE)).thenReturn(0L);
        when(sessions.sumReservedBytes(eq(USER), any(), anyLong())).thenReturn(0L);
    }

    private UploadSession session(long id, String key, String provider, String uploadId, long fileSize, UploadSessionStatus status) {
        PartPlan plan = PartPlan.of(fileSize);
        return UploadSession.builder()
                .id(id).userIdx(USER).finalObjectKey(key).storageProvider(provider).bucket("fileinnout-cloud")
                .uploadId(uploadId).fileSize(fileSize).partCount(plan.partCount()).partSize(plan.partSize())
                .contentType("application/octet-stream").status(status)
                .expiresAt(LocalDateTime.now().plusMinutes(30)).createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now())
                .build();
    }

    private UploadSession multipartSession() {
        return session(7L, KEY, "minio", "up-1", 171 * MIB, UploadSessionStatus.PENDING);
    }

    private List<UploadedPart> listed171() {
        return List.of(new UploadedPart(1, 80 * MIB, "\"e1\""), new UploadedPart(2, 80 * MIB, "\"e2\""),
                new UploadedPart(3, 11 * MIB, "\"e3\""));
    }

    private UploadDto.CompleteReq completeReq(UploadDto.PartETag... parts) {
        return UploadDto.CompleteReq.builder()
                .fileOriginName("f.bin").fileFormat("bin").fileSize(171 * MIB).finalObjectKey(KEY)
                .parts(parts == null ? null : Arrays.asList(parts)).build();
    }

    private UploadDto.PartETag part(int number, String etag) {
        return UploadDto.PartETag.builder().partNumber(number).etag(etag).build();
    }

    private void readyToComplete(UploadSession session, long actualSize) {
        when(sessions.findByUserIdxAndFinalObjectKey(USER, session.getFinalObjectKey())).thenReturn(Optional.of(session));
        when(sessions.transition(eq(session.getId()), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.COMPLETING), any())).thenReturn(1);
        when(sessions.transition(eq(session.getId()), eq(UploadSessionStatus.COMPLETING), eq(UploadSessionStatus.COMPLETED), any())).thenReturn(1);
        when(gateway.headSize(any(), eq(session.getFinalObjectKey())))
                .thenReturn(OptionalLong.empty(), OptionalLong.of(actualSize));
        when(uploadFolderService.saveCompletedUpload(eq(USER), any(), anyString(), anyString(), anyLong(), eq(session.getFinalObjectKey())))
                .thenReturn(FileInfo.builder().idx(99L).fileSavePath(session.getFinalObjectKey()).build());
    }

    private void assertStatus(Runnable action, BaseResponseStatus expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BaseException.class,
                e -> assertThat(e.getStatus()).isEqualTo(expected));
    }

    // ────────── init ──────────

    @Test
    void initMultipartCreatesSessionAndPartUrls() {
        when(gateway.createMultipartUpload(any(), anyString(), anyString())).thenReturn("up-1");
        when(gateway.presignUploadPart(any(), anyString(), eq("up-1"), anyInt(), any()))
                .thenAnswer(inv -> "https://minio.fileinnout.com/part" + inv.getArgument(3));
        when(sessions.save(any(UploadSession.class))).thenAnswer(inv -> inv.getArgument(0));

        List<UploadDto.ChunkRes> responses = service.init(USER, List.of(UploadDto.InitReq.builder()
                .fileOriginName("big.bin").fileFormat("bin").fileSize(171 * MIB).contentType("application/zip").build()));

        assertThat(responses).hasSize(3);
        assertThat(responses).extracting(UploadDto.ChunkRes::getPartitionIndex).containsExactly(1, 2, 3);
        assertThat(responses).extracting(UploadDto.ChunkRes::getPartOffset).containsExactly(0L, 80 * MIB, 160 * MIB);
        assertThat(responses).extracting(UploadDto.ChunkRes::getPartSize).containsExactly(80 * MIB, 80 * MIB, 11 * MIB);
        assertThat(responses).extracting(UploadDto.ChunkRes::getPresignedUploadUrl)
                .containsExactly("https://minio.fileinnout.com/part1", "https://minio.fileinnout.com/part2", "https://minio.fileinnout.com/part3");
        assertThat(responses).allSatisfy(r -> {
            assertThat(r.getPartitioned()).isTrue();
            assertThat(r.getObjectKey()).isEqualTo(r.getFinalObjectKey());
            assertThat(r.getFinalObjectKey()).startsWith("10/").endsWith(".bin");
        });

        ArgumentCaptor<UploadSession> saved = ArgumentCaptor.forClass(UploadSession.class);
        verify(sessions).save(saved.capture());
        assertThat(saved.getValue().getStorageProvider()).isEqualTo("minio");
        assertThat(saved.getValue().getUploadId()).isEqualTo("up-1");
        assertThat(saved.getValue().getPartCount()).isEqualTo(3);
        assertThat(saved.getValue().getPartSize()).isEqualTo(80 * MIB);
        assertThat(saved.getValue().getFileSize()).isEqualTo(171 * MIB);
        assertThat(saved.getValue().getStatus()).isEqualTo(UploadSessionStatus.PENDING);
    }

    @Test
    void initSmallFileUsesSinglePartMultipartSoUrlDiesAfterComplete() {
        when(gateway.createMultipartUpload(any(), anyString(), anyString())).thenReturn("up-small");
        when(gateway.presignUploadPart(any(), anyString(), eq("up-small"), eq(1), any())).thenReturn("https://minio.fileinnout.com/part1");
        when(sessions.save(any(UploadSession.class))).thenAnswer(inv -> inv.getArgument(0));

        List<UploadDto.ChunkRes> responses = service.init(USER, List.of(UploadDto.InitReq.builder()
                .fileOriginName("small.txt").fileFormat("txt").fileSize(MIB).build()));

        assertThat(responses).singleElement().satisfies(r -> {
            assertThat(r.getPartitioned()).isFalse(); // 화면에서는 한 번에 올리는 파일
            assertThat(r.getPartOffset()).isZero();
            assertThat(r.getPartSize()).isEqualTo(MIB);
            assertThat(r.getPresignedUploadUrl()).isEqualTo("https://minio.fileinnout.com/part1");
        });
        verify(gateway, never()).presignPut(any(), anyString(), anyLong(), any());
        ArgumentCaptor<UploadSession> saved = ArgumentCaptor.forClass(UploadSession.class);
        verify(sessions).save(saved.capture());
        assertThat(saved.getValue().getUploadId()).isEqualTo("up-small");
        assertThat(saved.getValue().getPartCount()).isEqualTo(1);
    }

    @Test
    void initEmptyFileUsesPutSignedWithZeroLength() {
        when(gateway.presignPut(any(), anyString(), eq(0L), any())).thenReturn("https://minio.fileinnout.com/put");
        when(sessions.save(any(UploadSession.class))).thenAnswer(inv -> inv.getArgument(0));

        List<UploadDto.ChunkRes> responses = service.init(USER, List.of(UploadDto.InitReq.builder()
                .fileOriginName("empty.txt").fileFormat("txt").fileSize(0L).build()));

        assertThat(responses).singleElement().satisfies(r ->
                assertThat(r.getPresignedUploadUrl()).isEqualTo("https://minio.fileinnout.com/put"));
        verify(gateway, never()).createMultipartUpload(any(), anyString(), anyString());
    }

    @Test
    void initLocksUserRowBeforeCheckingCountAndQuota() {
        when(gateway.createMultipartUpload(any(), anyString(), anyString())).thenReturn("up-1");
        when(sessions.save(any(UploadSession.class))).thenAnswer(inv -> inv.getArgument(0));

        service.init(USER, List.of(UploadDto.InitReq.builder()
                .fileOriginName("a.bin").fileFormat("bin").fileSize(MIB).build()));

        // 잠금 → 확인 → 세션 저장 순서여야 동시에 들어온 시작 요청이 같은 남은 용량을 나눠 갖지 않는다
        InOrder order = inOrder(sessions);
        order.verify(sessions).lockUser(USER);
        order.verify(sessions).sumReservedBytes(eq(USER), any(), eq(0L));
        order.verify(sessions).save(any(UploadSession.class));
    }

    @Test
    void initCountsUnfinishedUploadsAgainstFreeFileLimit() {
        when(storagePlanService.resolveQuota(USER)).thenReturn(new StoragePlanService.StorageQuota(
                "FREE", "FREE", "FREE", 100L * MIB, 0L, 100L * MIB, false, false, 100L * MIB, 1));
        when(fileUpDownloadRepository.countStoredFilesByUser(USER, FileNodeType.FILE)).thenReturn(0L);
        when(sessions.countActive(eq(USER), any())).thenReturn(1L); // 먼저 시작한 업로드가 아직 진행 중

        assertStatus(() -> service.init(USER, List.of(UploadDto.InitReq.builder()
                .fileOriginName("b.txt").fileFormat("txt").fileSize(MIB).build())), BaseResponseStatus.FILE_COUNT_WRONG);
        verify(sessions, never()).save(any(UploadSession.class));
        verifyNoInteractions(gateway);
    }

    // ────────── complete ──────────

    @Test
    void completeMultipartWithMatchingETagsCompletesAndReturnsSavedIdx() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171());

        UploadDto.CompleteRes result = service.complete(USER, completeReq(part(1, "\"E1\""), part(2, "e2"), part(3, "e3")));

        assertThat(result.getIdx()).isEqualTo(99L);
        verify(gateway).completeMultipartUpload(argThat(t -> "minio".equals(t.provider())), eq(KEY), eq("up-1"), eq(listed171()));
        verify(sessions).transition(eq(7L), eq(UploadSessionStatus.COMPLETING), eq(UploadSessionStatus.COMPLETED), any());
        // 자기 예약은 크기가 아니라 세션 번호로 뺀다 (만료돼 이미 빠진 예약을 또 빼지 않게)
        verify(sessions).sumReservedBytes(eq(USER), any(), eq(7L));
    }

    @Test
    void completeWhenFileRowAlreadySavedOnlyMarksCompleted() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        // 지난 시도에서 파일 행은 저장(별도 트랜잭션)됐는데 그 뒤에 실패해 세션이 PENDING으로 돌아간 경우
        when(fileUpDownloadRepository.findByUser_IdxAndFileSavePath(USER, KEY))
                .thenReturn(Optional.of(FileInfo.builder().idx(99L).fileOriginName("f.bin").fileFormat("bin").fileSavePath(KEY).build()));

        assertThat(service.complete(USER, completeReq()).getIdx()).isEqualTo(99L);

        verify(sessions).transition(eq(7L), eq(UploadSessionStatus.COMPLETING), eq(UploadSessionStatus.COMPLETED), any());
        verify(sessions, never()).sumReservedBytes(any(), any(), anyLong()); // 용량을 다시 매기지 않음
        verify(uploadFolderService, never()).saveCompletedUpload(any(), any(), any(), any(), anyLong(), any());
        verifyNoInteractions(gateway);
    }

    @Test
    void completeRejectsWhenClientETagDiffers() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171());

        assertStatus(() -> service.complete(USER, completeReq(part(1, "e1"), part(2, "zz"), part(3, "e3"))),
                BaseResponseStatus.UPLOAD_PART_MISMATCH);
        verify(gateway, never()).completeMultipartUpload(any(), anyString(), anyString(), any());
        verify(sessions).transition(eq(7L), eq(UploadSessionStatus.COMPLETING), eq(UploadSessionStatus.PENDING), any());
    }

    @Test
    void completeRejectsWhenPartMissing() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171().subList(0, 2));

        assertStatus(() -> service.complete(USER, completeReq()), BaseResponseStatus.UPLOAD_PART_MISMATCH);
        verify(gateway, never()).completeMultipartUpload(any(), anyString(), anyString(), any());
    }

    @Test
    void completeRejectsWhenPartSizeDiffersFromPlan() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        List<UploadedPart> wrong = new ArrayList<>(listed171());
        wrong.set(1, new UploadedPart(2, 79 * MIB, "\"e2\""));
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(wrong);

        assertStatus(() -> service.complete(USER, completeReq()), BaseResponseStatus.UPLOAD_PART_MISMATCH);
    }

    @Test
    void completeRejectsDuplicateOrOutOfRangeClientParts() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171());

        assertStatus(() -> service.complete(USER, completeReq(part(1, "e1"), part(1, "e1"))), BaseResponseStatus.UPLOAD_PART_MISMATCH);
        when(gateway.headSize(any(), eq(KEY))).thenReturn(OptionalLong.empty()); // 아직 조립 전
        assertStatus(() -> service.complete(USER, completeReq(part(4, "e4"))), BaseResponseStatus.UPLOAD_PART_MISMATCH);
    }

    @Test
    void completeWithoutClientPartsUsesListedETags() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171());

        service.complete(USER, completeReq((UploadDto.PartETag[]) null));

        verify(gateway).completeMultipartUpload(any(), eq(KEY), eq("up-1"), eq(listed171()));
    }

    @Test
    void completeFillsMissingETagsFromListParts() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        when(gateway.listParts(any(), eq(KEY), eq("up-1"))).thenReturn(listed171());

        service.complete(USER, completeReq(part(1, "e1"), part(2, null), part(3, "e3")));

        verify(gateway).completeMultipartUpload(any(), eq(KEY), eq("up-1"), eq(listed171()));
    }

    @Test
    void completeSkipsAssemblyWhenFinalObjectAlreadyAssembled() {
        UploadSession session = multipartSession();
        readyToComplete(session, 171 * MIB);
        // 지난 시도에서 저장소 조립은 끝났는데 DB 저장 전에 실패한 경우
        when(gateway.headSize(any(), eq(KEY))).thenReturn(OptionalLong.of(171 * MIB));

        assertThat(service.complete(USER, completeReq()).getIdx()).isEqualTo(99L);
        verify(gateway, never()).listParts(any(), anyString(), anyString());
        verify(gateway, never()).completeMultipartUpload(any(), anyString(), anyString(), any());
    }

    @Test
    void secondCompleteReturnsSameFile() {
        UploadSession done = session(7L, KEY, "minio", "up-1", 171 * MIB, UploadSessionStatus.COMPLETED);
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(done));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.COMPLETING), any())).thenReturn(0);
        when(sessions.findById(7L)).thenReturn(Optional.of(done));
        when(fileUpDownloadRepository.findByUser_IdxAndFileSavePath(USER, KEY))
                .thenReturn(Optional.of(FileInfo.builder().idx(99L).fileOriginName("f.bin").fileFormat("bin").fileSavePath(KEY).build()));

        assertThat(service.complete(USER, completeReq()).getIdx()).isEqualTo(99L);
        verifyNoInteractions(gateway);
        // 앞 요청이 커밋한 상태·파일 행을 보려면 새 트랜잭션에서 다시 읽어야 한다 (REPEATABLE READ)
        verify(transactionManager).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    void secondCompleteRejectsWhenSessionWasAborted() {
        UploadSession aborted = session(7L, KEY, "minio", "up-1", 171 * MIB, UploadSessionStatus.ABORTED);
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(aborted));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.COMPLETING), any())).thenReturn(0);
        when(sessions.findById(7L)).thenReturn(Optional.of(aborted));

        assertStatus(() -> service.complete(USER, completeReq()), BaseResponseStatus.UPLOAD_SESSION_NOT_FOUND);
    }

    @Test
    void completeWhileCompletingThrowsInProgress() {
        UploadSession busy = session(7L, KEY, "minio", "up-1", 171 * MIB, UploadSessionStatus.COMPLETING);
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(busy));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.COMPLETING), any())).thenReturn(0);
        when(sessions.findById(7L)).thenReturn(Optional.of(busy));

        assertStatus(() -> service.complete(USER, completeReq()), BaseResponseStatus.UPLOAD_IN_PROGRESS);
        verifyNoInteractions(gateway);
    }

    @Test
    void completeUsesSessionProviderNotCurrentProvider() {
        properties.setProvider("s3"); // 그 사이 R2로 전환됨
        UploadSession single = session(8L, "10/s.txt", "minio", null, 5, UploadSessionStatus.PENDING);
        readyToComplete(single, 5);
        when(gateway.headSize(any(), eq("10/s.txt"))).thenReturn(OptionalLong.of(5));

        service.complete(USER, UploadDto.CompleteReq.builder()
                .fileOriginName("s.txt").fileFormat("txt").fileSize(5L).finalObjectKey("10/s.txt").build());

        verify(gateway).headSize(argThat(t -> "minio".equals(t.provider()) && "http://minio:9000".equals(t.endpoint())), eq("10/s.txt"));
        verify(gateway, never()).headSize(argThat(t -> "s3".equals(t.provider())), anyString());
    }

    @Test
    void completeRetriesHeadSizeAndNeverUsesClientSize() {
        UploadSession single = session(8L, "10/s.txt", "minio", null, 5, UploadSessionStatus.PENDING);
        readyToComplete(single, 5);
        StorageUnavailableException down = new StorageUnavailableException("head", null);
        when(gateway.headSize(any(), eq("10/s.txt"))).thenThrow(down, down).thenReturn(OptionalLong.of(5));
        UploadDto.CompleteReq request = UploadDto.CompleteReq.builder()
                .fileOriginName("s.txt").fileFormat("txt").fileSize(5L).finalObjectKey("10/s.txt").build();

        assertThat(service.complete(USER, request).getIdx()).isEqualTo(99L);

        when(gateway.headSize(any(), eq("10/s.txt"))).thenThrow(down);
        assertStatus(() -> service.complete(USER, request), BaseResponseStatus.FILE_UPLOADURL_FAIL);
    }

    @Test
    void completeRejectsWhenActualSizeDiffersFromPlan() {
        UploadSession single = session(8L, "10/s.txt", "minio", null, 5, UploadSessionStatus.PENDING);
        readyToComplete(single, 5);
        when(gateway.headSize(any(), eq("10/s.txt"))).thenReturn(OptionalLong.of(6));

        assertStatus(() -> service.complete(USER, UploadDto.CompleteReq.builder()
                        .fileOriginName("s.txt").fileFormat("txt").fileSize(5L).finalObjectKey("10/s.txt").build()),
                BaseResponseStatus.UPLOAD_PART_MISMATCH);
        verify(uploadFolderService, never()).saveCompletedUpload(any(), any(), any(), any(), anyLong(), any());
    }

    @Test
    void completeWithoutSessionFallsBackToLegacyCompose() throws Exception {
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.empty());
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(160 * MIB + 1);
        // 최종 객체는 처음엔 없고(→ 합치기) 그 뒤엔 있음
        when(minioClient.statObject(any(StatObjectArgs.class))).thenAnswer(new org.mockito.stubbing.Answer<StatObjectResponse>() {
            int finalCalls = 0;
            @Override
            public StatObjectResponse answer(org.mockito.invocation.InvocationOnMock inv) throws Exception {
                StatObjectArgs args = inv.getArgument(0);
                if (KEY.equals(args.object()) && finalCalls++ == 0) {
                    throw new RuntimeException("not found");
                }
                return stat;
            }
        });
        when(minioClient.removeObjects(any())).thenReturn(List.of());
        when(uploadFolderService.saveCompletedUpload(eq(USER), any(), anyString(), anyString(), anyLong(), eq(KEY)))
                .thenReturn(FileInfo.builder().idx(55L).fileSavePath(KEY).build());

        UploadDto.CompleteRes result = service.complete(USER, UploadDto.CompleteReq.builder()
                .fileOriginName("f.bin").fileFormat("bin").fileSize(160 * MIB + 1).finalObjectKey(KEY)
                .chunkObjectKeys(List.of("10/tmp/x.part00001of00002.bin", "10/tmp/x.part00002of00002.bin")).build());

        assertThat(result.getIdx()).isEqualTo(55L);
        verify(minioClient).composeObject(any());
        verifyNoInteractions(gateway);
    }

    @Test
    void legacyCompleteRejectsWholeRequestWhenAnyKeyIsNotTemporary() throws Exception {
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.empty());

        assertStatus(() -> service.complete(USER, UploadDto.CompleteReq.builder()
                .fileOriginName("f.bin").fileFormat("bin").fileSize(160 * MIB + 1).finalObjectKey(KEY)
                .chunkObjectKeys(List.of("10/tmp/x.part00001of00002.bin", "10/other.bin")).build()),
                BaseResponseStatus.UPLOAD_PART_MISMATCH);
        verify(minioClient, never()).composeObject(any());
        verify(minioClient, never()).removeObjects(any());
    }

    @Test
    void legacyChunkKeysOnlyAcceptTemporaryPartsOfUser() {
        assertThat(UploadService.legacyChunkKeys(USER, List.of("10/tmp/a.part00001of00002.bin", "10/real.bin",
                "11/tmp/b.part00001of00002.bin", " 10/tmp/c.part00002of00002.bin ")))
                .containsExactly("10/tmp/a.part00001of00002.bin", "10/tmp/c.part00002of00002.bin");
    }

    // ────────── abort / expire / refresh ──────────

    @Test
    void abortPendingMultipartAbortsUpload() {
        UploadSession session = multipartSession();
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(session));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.ABORTED), any())).thenReturn(1);

        UploadDto.ActionRes result = service.abort(USER, UploadDto.AbortReq.builder().finalObjectKey(KEY).build());

        assertThat(result.getAffectedCount()).isEqualTo(1);
        verify(gateway).abortMultipartUpload(argThat(t -> "minio".equals(t.provider())), eq(KEY), eq("up-1"));
        // 조립까지 끝났는데 완료가 실패한 경우 남는 최종 객체도 지운다 (파일 행이 없으니)
        verify(gateway).deleteObject(any(), eq(KEY));
    }

    @Test
    void abortKeepsObjectThatAFileRowPointsTo() {
        UploadSession session = multipartSession();
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(session));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.ABORTED), any())).thenReturn(1);
        when(fileUpDownloadRepository.findByUser_IdxAndFileSavePath(USER, KEY))
                .thenReturn(Optional.of(FileInfo.builder().idx(99L).fileSavePath(KEY).build()));

        service.abort(USER, UploadDto.AbortReq.builder().finalObjectKey(KEY).build());

        verify(gateway).abortMultipartUpload(any(), eq(KEY), eq("up-1"));
        verify(gateway, never()).deleteObject(any(), anyString());
    }

    @Test
    void abortAfterCompletedDeletesNothing() {
        UploadSession done = session(7L, KEY, "minio", "up-1", 171 * MIB, UploadSessionStatus.COMPLETED);
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(done));
        when(sessions.transition(eq(7L), eq(UploadSessionStatus.PENDING), eq(UploadSessionStatus.ABORTED), any())).thenReturn(0);

        UploadDto.ActionRes result = service.abort(USER, UploadDto.AbortReq.builder().finalObjectKey(KEY)
                .chunkObjectKeys(List.of(KEY)).build());

        assertThat(result.getAffectedCount()).isZero();
        verifyNoInteractions(gateway);
        verify(minioClient, never()).removeObjects(any());
    }

    @Test
    void expireStaleSessionsAbortsMultipartAndDeletesUnsavedSingle() {
        UploadSession multipart = multipartSession();
        UploadSession single = session(8L, "10/s.txt", "minio", null, 5, UploadSessionStatus.PENDING);
        when(sessions.findTop100ByStatusAndExpiresAtBefore(eq(UploadSessionStatus.PENDING), any())).thenReturn(List.of(multipart, single));
        when(sessions.expire(anyLong(), any())).thenReturn(1);
        when(fileUpDownloadRepository.findByUser_IdxAndFileSavePath(USER, "10/s.txt")).thenReturn(Optional.empty());

        assertThat(service.expireStaleSessions()).isEqualTo(2);

        verify(gateway).abortMultipartUpload(any(), eq(KEY), eq("up-1"));
        verify(gateway).deleteObject(any(), eq("10/s.txt"));
    }

    @Test
    void expireContinuesWhenStorageFails() {
        UploadSession multipart = multipartSession();
        when(sessions.findTop100ByStatusAndExpiresAtBefore(eq(UploadSessionStatus.PENDING), any())).thenReturn(List.of(multipart));
        when(sessions.expire(anyLong(), any())).thenReturn(1);
        org.mockito.Mockito.doThrow(new StorageUnavailableException("abort", null))
                .when(gateway).abortMultipartUpload(any(), anyString(), anyString());

        assertThat(service.expireStaleSessions()).isEqualTo(1);
    }

    @Test
    void expireSkipsSessionExtendedAfterListing() {
        UploadSession multipart = multipartSession();
        when(sessions.findTop100ByStatusAndExpiresAtBefore(eq(UploadSessionStatus.PENDING), any())).thenReturn(List.of(multipart));
        when(sessions.expire(anyLong(), any())).thenReturn(0); // 그 사이 URL을 새로 받아 기한이 늘어남

        assertThat(service.expireStaleSessions()).isZero();
        verifyNoInteractions(gateway);
    }

    @Test
    void refreshPartUrlsExtendsSessionAndReturnsRequestedParts() {
        UploadSession session = multipartSession();
        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(session));
        when(sessions.extend(eq(7L), any(), any())).thenReturn(1);
        when(gateway.presignUploadPart(any(), eq(KEY), eq("up-1"), anyInt(), any()))
                .thenAnswer(inv -> "https://minio.fileinnout.com/fresh" + inv.getArgument(3));

        List<UploadDto.ChunkRes> fresh = service.refreshPartUrls(USER, UploadDto.RefreshPartUrlsReq.builder()
                .finalObjectKey(KEY).partNumbers(List.of(2, 3)).build());

        assertThat(fresh).extracting(UploadDto.ChunkRes::getPartitionIndex).containsExactly(2, 3);
        assertThat(fresh).extracting(UploadDto.ChunkRes::getPartOffset).containsExactly(80 * MIB, 160 * MIB);
        assertThat(fresh).extracting(UploadDto.ChunkRes::getPresignedUploadUrl)
                .containsExactly("https://minio.fileinnout.com/fresh2", "https://minio.fileinnout.com/fresh3");
        verify(sessions).extend(eq(7L), any(), any());
    }

    @Test
    void refreshPartUrlsRejectsOtherUsersAndBadParts() {
        // 남의 키는 접두사 검사에서 막힌다
        assertStatus(() -> service.refreshPartUrls(11L, UploadDto.RefreshPartUrlsReq.builder()
                .finalObjectKey(KEY).partNumbers(List.of(1)).build()), BaseResponseStatus.REQUEST_ERROR);

        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.of(multipartSession()));
        assertStatus(() -> service.refreshPartUrls(USER, UploadDto.RefreshPartUrlsReq.builder()
                .finalObjectKey(KEY).partNumbers(List.of(4)).build()), BaseResponseStatus.REQUEST_ERROR);

        when(sessions.findByUserIdxAndFinalObjectKey(USER, KEY)).thenReturn(Optional.empty());
        assertStatus(() -> service.refreshPartUrls(USER, UploadDto.RefreshPartUrlsReq.builder()
                .finalObjectKey(KEY).partNumbers(List.of(1)).build()), BaseResponseStatus.UPLOAD_SESSION_NOT_FOUND);
    }

    @Test
    void pendingReservedBytesComeFromSessions() {
        when(sessions.sumAllReservedBytes(any())).thenReturn(123L);

        assertThat(service.getPendingReservedBytes()).isEqualTo(123L);
    }

    @SuppressWarnings("unused")
    private StorageTarget minioTarget() {
        return properties.target("minio");
    }
}
