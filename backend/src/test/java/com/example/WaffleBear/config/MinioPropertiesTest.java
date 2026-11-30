package com.example.WaffleBear.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MinioPropertiesTest {

    @Test
    void publicEndpointFallsBackToInternalEndpointWhenNotConfigured() {
        MinioProperties properties = new MinioProperties();
        properties.setEndpoint("http://minio:9000");

        assertThat(properties.getPublicEndpoint()).isEqualTo("http://minio:9000");
    }

    @Test
    void publicEndpointUsesExternalHttpsHostWhenConfigured() {
        MinioProperties properties = new MinioProperties();
        properties.setEndpoint("http://minio:9000");
        properties.setPublicEndpoint("https://minio.fileinnout.com");

        assertThat(properties.getPublicEndpoint()).isEqualTo("https://minio.fileinnout.com");
    }

    private MinioProperties bothProviders() {
        MinioProperties properties = new MinioProperties();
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
        return properties;
    }

    @Test
    void targetForMinioUsesMinioValues() {
        MinioProperties properties = bothProviders();
        properties.setProvider("s3"); // 현재 저장소와 상관없이 요청한 저장소 값을 돌려준다

        StorageTarget target = properties.target("minio");

        assertThat(target.provider()).isEqualTo("minio");
        assertThat(target.endpoint()).isEqualTo("http://minio:9000");
        assertThat(target.publicEndpoint()).isEqualTo("https://minio.fileinnout.com");
        assertThat(target.region()).isEqualTo("ap-northeast-2");
        assertThat(target.accessKey()).isEqualTo("minio-user");
        assertThat(target.secretKey()).isEqualTo("minio-secret");
        assertThat(target.bucket()).isEqualTo("fileinnout-cloud");
    }

    @Test
    void targetForS3UsesS3ValuesAndS3Region() {
        MinioProperties properties = bothProviders();

        StorageTarget target = properties.target("s3");

        assertThat(target.provider()).isEqualTo("s3");
        assertThat(target.endpoint()).isEqualTo("https://acct.r2.cloudflarestorage.com");
        assertThat(target.publicEndpoint()).isEqualTo("https://acct.r2.cloudflarestorage.com");
        assertThat(target.region()).isEqualTo("auto");
        assertThat(target.accessKey()).isEqualTo("r2-key");
        assertThat(target.bucket()).isEqualTo("fileinnout-cloud");
    }

    @Test
    void targetForS3UsesS3PublicEndpointWhenConfigured() {
        MinioProperties properties = bothProviders();
        properties.setS3PublicEndpoint("https://files.example.com");

        assertThat(properties.target("s3").publicEndpoint()).isEqualTo("https://files.example.com");
    }

    @Test
    void targetForS3FallsBackToRegionWhenS3RegionBlank() {
        MinioProperties properties = bothProviders();
        properties.setS3Region(" ");

        assertThat(properties.target("s3").region()).isEqualTo("ap-northeast-2");
    }

    @Test
    void currentTargetFollowsProvider() {
        MinioProperties properties = bothProviders();
        properties.setProvider("S3");

        assertThat(properties.currentTarget().provider()).isEqualTo("s3");
    }

    @Test
    void getRegionUsesS3RegionWhenProviderIsS3() {
        MinioProperties properties = bothProviders();
        properties.setProvider("s3");

        assertThat(properties.getRegion()).isEqualTo("auto");
    }

    @Test
    void publicEndpointUsesS3EndpointWhenProviderIsS3() {
        MinioProperties properties = bothProviders();
        properties.setProvider("s3");

        // MINIO_PUBLIC_API(옛 MinIO 공개 주소)를 바꾸지 않아도 R2 주소로 서명한다
        assertThat(properties.getPublicEndpoint()).isEqualTo("https://acct.r2.cloudflarestorage.com");
    }

    @Test
    void getRegionUsesMinioRegionWhenProviderIsMinio() {
        MinioProperties properties = bothProviders();

        assertThat(properties.getRegion()).isEqualTo("ap-northeast-2");
    }
}
