package com.example.WaffleBear.file.upload.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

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
    void refreshRequestReadsPartNumbers() throws Exception {
        UploadDto.RefreshPartUrlsReq request = mapper.readValue(
                "{\"finalObjectKey\":\"1/a.bin\",\"partNumbers\":[2,3]}", UploadDto.RefreshPartUrlsReq.class);

        assertThat(request.getPartNumbers()).containsExactly(2, 3);
    }
}
