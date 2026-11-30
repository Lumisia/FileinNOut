package com.example.WaffleBear.file.upload.storage;

import com.example.WaffleBear.config.StorageTarget;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListPartsRequest;
import software.amazon.awssdk.services.s3.model.ListPartsResponse;
import software.amazon.awssdk.services.s3.model.NoSuchUploadException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * AWS SDK v2로 S3 호환 저장소(MinIO, Cloudflare R2)를 부른다.
 * 저장소마다 서버용 클라이언트(내부 주소)와 서명용 presigner(공개 주소)를 한 번 만들어 재사용한다.
 * MinIO·R2 모두 path-style 주소를 쓴다.
 */
@Component
public class S3UploadStorageGateway implements UploadStorageGateway {

    private static final int LIST_PARTS_PAGE_SIZE = 1000;

    private final Map<String, S3Client> clients = new ConcurrentHashMap<>();
    private final Map<String, S3Presigner> presigners = new ConcurrentHashMap<>();

    @Override
    public String createMultipartUpload(StorageTarget target, String key, String contentType) {
        return call("create multipart " + key, () -> client(target).createMultipartUpload(
                CreateMultipartUploadRequest.builder()
                        .bucket(target.bucket())
                        .key(key)
                        .contentType(contentType)
                        .build()
        ).uploadId());
    }

    @Override
    public String presignUploadPart(StorageTarget target, String key, String uploadId, int partNumber, Duration ttl) {
        return call("presign part " + partNumber, () -> presigner(target).presignUploadPart(
                UploadPartPresignRequest.builder()
                        .signatureDuration(ttl)
                        .uploadPartRequest(UploadPartRequest.builder()
                                .bucket(target.bucket())
                                .key(key)
                                .uploadId(uploadId)
                                .partNumber(partNumber)
                                .build())
                        .build()
        ).url().toString());
    }

    @Override
    public String presignPut(StorageTarget target, String key, long contentLength, Duration ttl) {
        return call("presign put " + key, () -> presigner(target).presignPutObject(
                PutObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .putObjectRequest(PutObjectRequest.builder()
                                .bucket(target.bucket())
                                .key(key)
                                .contentLength(contentLength)
                                .build())
                        .build()
        ).url().toString());
    }

    @Override
    public List<UploadedPart> listParts(StorageTarget target, String key, String uploadId) {
        return call("list parts " + key, () -> {
            List<UploadedPart> parts = new ArrayList<>();
            Integer marker = null;
            while (true) {
                ListPartsRequest.Builder request = ListPartsRequest.builder()
                        .bucket(target.bucket())
                        .key(key)
                        .uploadId(uploadId)
                        .maxParts(LIST_PARTS_PAGE_SIZE);
                if (marker != null) {
                    request.partNumberMarker(marker);
                }
                ListPartsResponse page = client(target).listParts(request.build());
                page.parts().forEach(part -> parts.add(new UploadedPart(part.partNumber(), part.size(), part.eTag())));
                if (!Boolean.TRUE.equals(page.isTruncated()) || page.nextPartNumberMarker() == null) {
                    break;
                }
                marker = page.nextPartNumberMarker();
            }
            parts.sort(Comparator.comparingInt(UploadedPart::partNumber));
            return parts;
        });
    }

    @Override
    public void completeMultipartUpload(StorageTarget target, String key, String uploadId, List<UploadedPart> parts) {
        List<CompletedPart> completed = parts.stream()
                .sorted(Comparator.comparingInt(UploadedPart::partNumber))
                .map(part -> CompletedPart.builder().partNumber(part.partNumber()).eTag(part.eTag()).build())
                .toList();
        call("complete multipart " + key, () -> client(target).completeMultipartUpload(
                CompleteMultipartUploadRequest.builder()
                        .bucket(target.bucket())
                        .key(key)
                        .uploadId(uploadId)
                        .multipartUpload(CompletedMultipartUpload.builder().parts(completed).build())
                        .build()
        ));
    }

    @Override
    public void abortMultipartUpload(StorageTarget target, String key, String uploadId) {
        try {
            client(target).abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(target.bucket())
                    .key(key)
                    .uploadId(uploadId)
                    .build());
        } catch (NoSuchUploadException alreadyGone) {
            // 이미 완료·취소된 업로드
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return;
            }
            throw new StorageUnavailableException("abort multipart " + key, e);
        } catch (SdkException e) {
            throw new StorageUnavailableException("abort multipart " + key, e);
        }
    }

    @Override
    public OptionalLong headSize(StorageTarget target, String key) {
        try {
            Long length = client(target).headObject(HeadObjectRequest.builder()
                    .bucket(target.bucket())
                    .key(key)
                    .build()).contentLength();
            return length == null ? OptionalLong.empty() : OptionalLong.of(length);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return OptionalLong.empty();
            }
            throw new StorageUnavailableException("head " + key, e);
        } catch (SdkException e) {
            throw new StorageUnavailableException("head " + key, e);
        }
    }

    @Override
    public void deleteObject(StorageTarget target, String key) {
        call("delete " + key, () -> client(target).deleteObject(DeleteObjectRequest.builder()
                .bucket(target.bucket())
                .key(key)
                .build()));
    }

    @PreDestroy
    void close() {
        clients.values().forEach(S3Client::close);
        presigners.values().forEach(S3Presigner::close);
    }

    private S3Client client(StorageTarget target) {
        return clients.computeIfAbsent(cacheKey(target, target.endpoint()), ignored -> S3Client.builder()
                .endpointOverride(URI.create(target.endpoint()))
                .region(Region.of(regionOf(target)))
                .credentialsProvider(credentials(target))
                .serviceConfiguration(pathStyle())
                .build());
    }

    private S3Presigner presigner(StorageTarget target) {
        return presigners.computeIfAbsent(cacheKey(target, target.publicEndpoint()), ignored -> S3Presigner.builder()
                .endpointOverride(URI.create(target.publicEndpoint()))
                .region(Region.of(regionOf(target)))
                .credentialsProvider(credentials(target))
                .serviceConfiguration(pathStyle())
                .build());
    }

    private static String cacheKey(StorageTarget target, String endpoint) {
        return target.provider() + "|" + endpoint + "|" + regionOf(target) + "|" + target.accessKey();
    }

    private static String regionOf(StorageTarget target) {
        String region = target.region();
        return region == null || region.isBlank() ? "us-east-1" : region.trim();
    }

    private static StaticCredentialsProvider credentials(StorageTarget target) {
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(target.accessKey(), target.secretKey()));
    }

    private static S3Configuration pathStyle() {
        return S3Configuration.builder().pathStyleAccessEnabled(true).build();
    }

    private static <T> T call(String what, Supplier<T> action) {
        try {
            return action.get();
        } catch (SdkException e) {
            throw new StorageUnavailableException(what, e);
        }
    }
}
