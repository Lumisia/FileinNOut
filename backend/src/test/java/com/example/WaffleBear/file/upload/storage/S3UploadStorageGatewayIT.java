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
        HttpResponse<Void> response = http.send(
                HttpRequest.newBuilder(URI.create(url)).PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.headers().firstValue("ETag").orElseThrow();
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

        put(gateway.presignPut(target, key, Duration.ofMinutes(5)), "hello".getBytes());

        assertThat(gateway.headSize(target, key)).hasValue(5);
        gateway.deleteObject(target, key);
        assertThat(gateway.headSize(target, key)).isEmpty();
    }

    @Test
    void abortOfUnknownUploadIsIgnored() {
        gateway.abortMultipartUpload(target(), "it-gateway/none.bin", "unknown-upload-id");
    }
}
