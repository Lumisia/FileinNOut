package com.example.WaffleBear.file.upload.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import static org.assertj.core.api.Assertions.assertThat;

/** 화면이 보내는 JSON 키와 서버 DTO가 맞는지 (안 맞으면 ETag 검증이 조용히 빠진다) */
class UploadDtoJsonTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void completeRequestReadsPartsWithEtag() throws Exception {
        UploadDto.CompleteReq request = mapper.readValue("""
                {"fileOriginName":"a.bin","fileFormat":"bin","fileSize":10,"finalObjectKey":"1/a.bin",
                 "parts":[{"partNumber":1,"etag":"\\"abc\\""},{"partNumber":2,"etag":null}]}
                """, UploadDto.CompleteReq.class);

        assertThat(request.getParts()).hasSize(2);
        assertThat(request.getParts().get(0).getPartNumber()).isEqualTo(1);
        assertThat(request.getParts().get(0).getEtag()).isEqualTo("\"abc\"");
        assertThat(request.getParts().get(1).getEtag()).isNull();
    }

    @Test
    void chunkResponseWritesPartOffsetAndSize() throws Exception {
        String json = mapper.writeValueAsString(UploadDto.ChunkRes.builder()
                .partitionIndex(2).partOffset(83886080L).partSize(1024L).build());

        assertThat(json).contains("\"partOffset\":83886080").contains("\"partSize\":1024");
    }

    @Test
    void requestsFromOldScreensWithChunkObjectKeysStillParse() throws Exception {
        // 배포 직후 옛 화면(이미 열린 탭)은 없어진 chunkObjectKeys를 계속 보낸다.
        // Spring Boot가 만드는 ObjectMapper(Jackson2ObjectMapperBuilder 기본값)는 모르는 키를 무시해야 한다
        ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();

        UploadDto.CompleteReq complete = bootMapper.readValue("""
                {"fileOriginName":"a.bin","finalObjectKey":"1/a.bin","chunkObjectKeys":[],
                 "parts":[{"partNumber":1,"etag":"e1"}]}
                """, UploadDto.CompleteReq.class);
        UploadDto.AbortReq abort = bootMapper.readValue(
                "{\"finalObjectKey\":\"1/a.bin\",\"chunkObjectKeys\":[\"1/a.bin\"]}", UploadDto.AbortReq.class);

        assertThat(complete.getParts()).singleElement().satisfies(part -> assertThat(part.getEtag()).isEqualTo("e1"));
        assertThat(abort.getFinalObjectKey()).isEqualTo("1/a.bin");
    }

    @Test
    void refreshRequestReadsPartNumbers() throws Exception {
        UploadDto.RefreshPartUrlsReq request = mapper.readValue(
                "{\"finalObjectKey\":\"1/a.bin\",\"partNumbers\":[2,3]}", UploadDto.RefreshPartUrlsReq.class);

        assertThat(request.getPartNumbers()).containsExactly(2, 3);
    }
}
