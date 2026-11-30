package com.example.WaffleBear.config;

/**
 * 한 저장소(minio 또는 s3 호환)에 접속하는 데 필요한 값 묶음.
 * 업로드 세션은 시작할 때의 저장소를 기억해 두고, 끝날 때까지 같은 저장소로 처리한다
 * (MinIO → R2 전환 중에 걸친 업로드도 완료되도록).
 *
 * @param endpoint       서버가 저장소 API를 부를 때 쓰는 주소 (클러스터 내부 주소일 수 있음)
 * @param publicEndpoint 브라우저에 줄 presigned URL의 주소
 */
public record StorageTarget(
        String provider,
        String endpoint,
        String publicEndpoint,
        String region,
        String accessKey,
        String secretKey,
        String bucket
) {
}
