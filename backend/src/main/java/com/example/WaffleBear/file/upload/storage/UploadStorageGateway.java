package com.example.WaffleBear.file.upload.storage;

import com.example.WaffleBear.config.StorageTarget;

import java.time.Duration;
import java.util.List;
import java.util.OptionalLong;

/**
 * 드라이브 업로드가 저장소에 하는 일을 한곳에 모은 창구.
 * 모든 호출은 어느 저장소로 갈지({@link StorageTarget})를 받는다. 업로드 세션은 시작한 저장소를
 * 기억해 두고 끝까지 같은 저장소로 처리한다.
 */
public interface UploadStorageGateway {

    /** multipart 업로드를 시작하고 uploadId를 돌려준다 */
    String createMultipartUpload(StorageTarget target, String key, String contentType);

    /** 조각 하나를 브라우저가 직접 올릴 presigned PUT URL */
    String presignUploadPart(StorageTarget target, String key, String uploadId, int partNumber, Duration ttl);

    /** 빈 파일용 단일 PUT URL. contentLength가 서명에 들어가 다른 크기로는 올릴 수 없다 */
    String presignPut(StorageTarget target, String key, long contentLength, Duration ttl);

    /** 실제로 올라간 조각 목록 (번호 순, 페이지를 모두 넘김) */
    List<UploadedPart> listParts(StorageTarget target, String key, String uploadId);

    void completeMultipartUpload(StorageTarget target, String key, String uploadId, List<UploadedPart> parts);

    /** 이미 없는 업로드면 성공으로 본다 */
    void abortMultipartUpload(StorageTarget target, String key, String uploadId);

    /** 객체 크기. 없으면 empty, 그 밖의 오류는 {@link StorageUnavailableException} */
    OptionalLong headSize(StorageTarget target, String key);

    void deleteObject(StorageTarget target, String key);

    record UploadedPart(int partNumber, long size, String eTag) {
    }
}
