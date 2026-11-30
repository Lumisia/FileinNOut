package com.example.WaffleBear.config;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
@ConfigurationProperties(prefix = "minio")
@Setter
@NoArgsConstructor
public class MinioProperties {
    private static final String DEFAULT_PROVIDER = "minio";

    private String provider;
    private String endpoint;
    private String publicEndpoint;
    private String accessKey;
    private String secretKey;
    private String bucket_cloud;
    private String bucket_work;
    private String region;

    private String s3Endpoint;
    private String s3PublicEndpoint;
    private String s3AccessKey;
    private String s3SecretKey;
    private String s3BucketCloud;
    private String s3BucketWork;
    private String s3Region;

    @Getter
    private int presignedUrlExpirySeconds = 6000;

    public String getProvider() {
        return normalizeProvider(provider);
    }

    public String getEndpoint() {
        return endpointFor(getProvider());
    }

    public String getPublicEndpoint() {
        return publicEndpointFor(getProvider());
    }

    public String getAccessKey() {
        return accessKeyFor(getProvider());
    }

    public String getSecretKey() {
        return secretKeyFor(getProvider());
    }

    // s3(R2 등)는 S3AMAZON_REGION(예: auto)을 쓴다. 비어 있으면 MINIO_REGION
    public String getRegion() {
        return regionFor(getProvider());
    }

    // --- 에러 해결을 위해 메서드 명칭을 기존과 동일하게 복구 (getBucket_cloud) ---
    public String getBucket_cloud() {
        return bucketCloudFor(getProvider());
    }

    /** 지금 설정된 저장소(STORAGE_PROVIDER)의 접속 값 */
    public StorageTarget currentTarget() {
        return target(getProvider());
    }

    /** 요청한 저장소의 접속 값. 업로드 세션은 시작한 저장소로 끝까지 처리할 때 쓴다 */
    public StorageTarget target(String rawProvider) {
        String targetProvider = normalizeProvider(rawProvider);
        return new StorageTarget(
                targetProvider,
                endpointFor(targetProvider),
                publicEndpointFor(targetProvider),
                regionFor(targetProvider),
                accessKeyFor(targetProvider),
                secretKeyFor(targetProvider),
                bucketCloudFor(targetProvider)
        );
    }

    private boolean isS3(String targetProvider) {
        return "s3".equals(targetProvider);
    }

    private String endpointFor(String targetProvider) {
        return isS3(targetProvider) ? firstNonBlank(s3Endpoint, endpoint) : endpoint;
    }

    // MinIO는 내부 주소와 공개 주소가 다르고, R2는 S3 API 주소가 곧 공개 주소다
    private String publicEndpointFor(String targetProvider) {
        if (isS3(targetProvider)) {
            return firstNonBlank(s3PublicEndpoint, s3Endpoint, publicEndpoint, endpoint);
        }
        return firstNonBlank(publicEndpoint, endpoint);
    }

    private String accessKeyFor(String targetProvider) {
        return isS3(targetProvider) ? firstNonBlank(s3AccessKey, accessKey) : accessKey;
    }

    private String secretKeyFor(String targetProvider) {
        return isS3(targetProvider) ? firstNonBlank(s3SecretKey, secretKey) : secretKey;
    }

    private String regionFor(String targetProvider) {
        return isS3(targetProvider) ? firstNonBlank(s3Region, region) : region;
    }

    private String bucketCloudFor(String targetProvider) {
        return isS3(targetProvider) ? firstNonBlank(s3BucketCloud, bucket_cloud) : bucket_cloud;
    }

    public String getBucket_work() {
        if (isS3Provider()) {
            return firstNonBlank(s3BucketWork, s3BucketCloud, bucket_work, bucket_cloud);
        }
        return firstNonBlank(bucket_work, bucket_cloud);
    }

    public boolean isS3Provider() {
        return "s3".equals(getProvider());
    }

    private String normalizeProvider(String rawProvider) {
        if (rawProvider == null || rawProvider.isBlank()) {
            return DEFAULT_PROVIDER;
        }
        return rawProvider.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
