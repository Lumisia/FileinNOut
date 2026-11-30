package com.example.WaffleBear.file.upload.storage;

import com.example.WaffleBear.config.StorageTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 S3 호환 저장소에 대한 통합 시험. 평소 빌드에서는 건너뛴다.
 * 실행: IT_S3_ENDPOINT, IT_S3_KEY, IT_S3_SECRET, IT_S3_BUCKET (선택 IT_S3_REGION, 기본 auto)를
 * 환경변수로 주고 `./gradlew test --tests '*S3UploadStorageGatewayIT'`.
 * 예) R2 시험 버킷 lumisia-r2-test, 또는 kubectl port-forward로 붙인 MinIO.
 */
@EnabledIfEnvironmentVariable(named = "IT_S3_ENDPOINT", matches = ".+")
class S3UploadStorageGatewayIT {

    private static final int MIB = 1024 * 1024;

    private final S3UploadStorageGateway gateway = new S3UploadStorageGateway();
    private final HttpClient http = HttpClient.newHttpClient();

    private StorageTarget target() {
        String endpoint = System.getenv("IT_S3_ENDPOINT");
        String region = System.getenv().getOrDefault("IT_S3_REGION", "auto");
        return new StorageTarget("it", endpoint, endpoint, region,
                System.getenv("IT_S3_KEY"), System.getenv("IT_S3_SECRET"), System.getenv("IT_S3_BUCKET"));
    }

    private String put(String url, byte[] body) throws Exception {
        HttpResponse<Void> response = send(url, body);
        assertThat(response.statusCode()).isEqualTo(200);
        return response.headers().firstValue("ETag").orElseThrow();
    }

    private HttpResponse<Void> send(String url, byte[] body) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(url)).PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                HttpResponse.BodyHandlers.discarding());
    }

    @Test
    void multipartThroughPresignedPartsCompletesAndReportsSize() throws Exception {
        StorageTarget target = target();
        String key = "it-gateway/" + UUID.randomUUID() + ".bin";
        byte[] first = new byte[5 * MIB];
        byte[] last = new byte[MIB];
        Arrays.fill(first, (byte) 1);
        Arrays.fill(last, (byte) 2);

        String uploadId = gateway.createMultipartUpload(target, key, "application/octet-stream");
        try {
            String eTag1 = put(gateway.presignUploadPart(target, key, uploadId, 1, Duration.ofMinutes(5)), first);
            String eTag2 = put(gateway.presignUploadPart(target, key, uploadId, 2, Duration.ofMinutes(5)), last);

            List<UploadStorageGateway.UploadedPart> parts = gateway.listParts(target, key, uploadId);
            assertThat(parts).extracting(UploadStorageGateway.UploadedPart::partNumber).containsExactly(1, 2);
            assertThat(parts).extracting(UploadStorageGateway.UploadedPart::size).containsExactly((long) first.length, (long) last.length);
            assertThat(ETags.same(parts.get(0).eTag(), eTag1)).isTrue();
            assertThat(ETags.same(parts.get(1).eTag(), eTag2)).isTrue();

            gateway.completeMultipartUpload(target, key, uploadId, parts);

            assertThat(gateway.headSize(target, key)).hasValue(first.length + last.length);
        } finally {
            gateway.abortMultipartUpload(target, key, uploadId);
            gateway.deleteObject(target, key);
        }
        assertThat(gateway.headSize(target, key)).isEmpty();
    }

    @Test
    void singlePresignedPutThenHeadAndDelete() throws Exception {
        StorageTarget target = target();
        String key = "it-gateway/" + UUID.randomUUID() + ".txt";

        put(gateway.presignPut(target, key, 5L, Duration.ofMinutes(5)), "hello".getBytes());

        assertThat(gateway.headSize(target, key)).hasValue(5);
        gateway.deleteObject(target, key);
        assertThat(gateway.headSize(target, key)).isEmpty();
    }

    @Test
    void singlePresignedPutRejectsOtherSize() throws Exception {
        StorageTarget target = target();
        String key = "it-gateway/" + UUID.randomUUID() + ".txt";
        try {
            // 크기가 서명에 들어가 있어 다른 크기로는 올릴 수 없다
            assertThat(send(gateway.presignPut(target, key, 5L, Duration.ofMinutes(5)), "hello world".getBytes())
                    .statusCode()).isNotEqualTo(200);
            assertThat(gateway.headSize(target, key)).isEmpty();
        } finally {
            gateway.deleteObject(target, key);
        }
    }

    @Test
    void partUrlCannotWriteAfterCompleteOrAbort() throws Exception {
        StorageTarget target = target();
        String key = "it-gateway/" + UUID.randomUUID() + ".bin";
        byte[] body = "small file".getBytes();

        String uploadId = gateway.createMultipartUpload(target, key, "application/octet-stream");
        String partUrl = gateway.presignUploadPart(target, key, uploadId, 1, Duration.ofMinutes(5));
        try {
            put(partUrl, body);
            gateway.completeMultipartUpload(target, key, uploadId, gateway.listParts(target, key, uploadId));
            assertThat(gateway.headSize(target, key)).hasValue(body.length);

            // 완료 뒤 같은 URL로 다시 올려도 완성된 파일은 바뀌지 않는다
            assertThat(send(partUrl, new byte[6 * MIB]).statusCode()).isNotEqualTo(200);
            assertThat(gateway.headSize(target, key)).hasValue(body.length);
        } finally {
            gateway.abortMultipartUpload(target, key, uploadId);
            gateway.deleteObject(target, key);
        }

        // 취소한 업로드의 URL로도 파일이 다시 생기지 않는다
        String abortedId = gateway.createMultipartUpload(target, key, "application/octet-stream");
        String abortedUrl = gateway.presignUploadPart(target, key, abortedId, 1, Duration.ofMinutes(5));
        gateway.abortMultipartUpload(target, key, abortedId);
        assertThat(send(abortedUrl, body).statusCode()).isNotEqualTo(200);
        assertThat(gateway.headSize(target, key)).isEmpty();
    }

    @Test
    void abortOfUnknownUploadIsIgnored() {
        gateway.abortMultipartUpload(target(), "it-gateway/none.bin", "unknown-upload-id");
    }
}
