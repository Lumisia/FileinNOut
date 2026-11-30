package com.example.WaffleBear.file.upload.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

public class UploadDto {

    // 파일을 업로드할 때 사용할 파일 정보들 클라이언트에서 이 내용으로 보냄
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class InitReq {
        private String fileOriginName;
        private String fileFormat;
        private Long fileSize;
        private String contentType;
        private Long parentId;
        private String relativePath;
        private Long lastModified;
    }

    // 파일을 업로드할 때 사용할 파일 정보들 클라이언트 응답용
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ChunkRes {
        private String fileOriginName;
        private String fileSaveName;
        private String fileFormat;
        private Long fileSize;
        private String contentType;
        private Long parentId;
        private String relativePath;
        private Long lastModified;
        private String presignedUploadUrl;
        private Integer presignedUrlExpiresIn;
        private String objectKey;
        private String finalObjectKey;
        private Integer partitionIndex;
        private Integer partitionCount;
        private Boolean partitioned;
        private Boolean uploaded;
        // 이 조각이 파일의 어디부터 몇 바이트인지 (화면이 자체 상수 대신 이 값으로 파일을 자른다)
        private Long partOffset;
        private Long partSize;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CompleteReq {
        private String fileOriginName;
        private String fileFormat;
        private Long fileSize;
        private String finalObjectKey;
        // 옛 방식(임시 조각 합치기)으로 시작한 업로드만 사용. 새 방식은 parts
        private List<String> chunkObjectKeys;
        // 조각마다 브라우저가 받은 ETag. 비어 있는 조각은 서버가 저장소의 조각 목록 값으로 채운다
        private List<PartETag> parts;
        private Long parentId;
        private String relativePath;
        private Long lastModified;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PartETag {
        private Integer partNumber;
        // JSON 키도 "etag" (eTag로 두면 Jackson이 getETag()를 etag로 읽어 키가 어긋남)
        private String etag;
    }

    // 업로드가 오래 걸려 조각 URL이 만료되기 전에 새 URL을 받는다
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RefreshPartUrlsReq {
        private String finalObjectKey;
        private List<Integer> partNumbers;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CompleteRes {
        private Long idx;
        private String fileOriginName;
        private String fileSaveName;
        private String fileFormat;
        private String finalObjectKey;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AbortReq {
        private String finalObjectKey;
        private List<String> chunkObjectKeys;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ActionRes {
        private String action;
        private Integer affectedCount;
    }
}
