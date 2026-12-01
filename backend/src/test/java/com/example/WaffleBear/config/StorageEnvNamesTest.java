package com.example.WaffleBear.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S3 호환 저장소 설정은 공급자와 상관없는 STORAGE_* 이름으로 받고,
 * 새 이름이 없을 때만 예전 이름(S3AMAZON_*)을 읽는다 (application.yml).
 */
class StorageEnvNamesTest {

    private static StandardEnvironment environmentWith(Map<String, Object> variables) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("test-env", variables));
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
        return environment;
    }

    @Test
    void neutralNamesAreRead() throws IOException {
        StandardEnvironment env = environmentWith(Map.of(
                "STORAGE_ENDPOINT", "https://storage.example.test",
                "STORAGE_ACCESS_KEY", "neutral-key",
                "STORAGE_SECRET_KEY", "neutral-secret",
                "STORAGE_CLOUD_BUCKET", "cloud-bucket",
                "STORAGE_WORKSPACE_BUCKET", "work-bucket",
                "STORAGE_REGION", "auto"));

        assertThat(env.getProperty("minio.s3-endpoint")).isEqualTo("https://storage.example.test");
        assertThat(env.getProperty("minio.s3-access-key")).isEqualTo("neutral-key");
        assertThat(env.getProperty("minio.s3-secret-key")).isEqualTo("neutral-secret");
        assertThat(env.getProperty("minio.s3-bucket-cloud")).isEqualTo("cloud-bucket");
        assertThat(env.getProperty("minio.s3-bucket-work")).isEqualTo("work-bucket");
        assertThat(env.getProperty("minio.s3-region")).isEqualTo("auto");
    }

    @Test
    void oldNamesStillWorkWhenNeutralNamesAreAbsent() throws IOException {
        StandardEnvironment env = environmentWith(Map.of(
                "S3AMAZON_API", "https://old.example.test",
                "S3AMAZON_NAME", "old-key",
                "S3AMAZON_REGION", "ap-northeast-2"));

        assertThat(env.getProperty("minio.s3-endpoint")).isEqualTo("https://old.example.test");
        assertThat(env.getProperty("minio.s3-access-key")).isEqualTo("old-key");
        assertThat(env.getProperty("minio.s3-region")).isEqualTo("ap-northeast-2");
    }

    @Test
    void neutralNameWinsOverOldName() throws IOException {
        StandardEnvironment env = environmentWith(Map.of(
                "STORAGE_ENDPOINT", "https://new.example.test",
                "S3AMAZON_API", "https://old.example.test"));

        assertThat(env.getProperty("minio.s3-endpoint")).isEqualTo("https://new.example.test");
    }

    @Test
    void missingNamesResolveToEmptyInsteadOfFailingStartup() throws IOException {
        StandardEnvironment env = environmentWith(Map.of());

        assertThat(env.getProperty("minio.s3-endpoint")).isEmpty();
        assertThat(env.getProperty("minio.s3-public-endpoint")).isEmpty();
    }
}
