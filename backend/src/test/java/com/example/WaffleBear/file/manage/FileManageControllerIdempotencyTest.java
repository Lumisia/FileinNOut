package com.example.WaffleBear.file.manage;

import com.example.WaffleBear.common.idempotency.IdempotencyService;
import com.example.WaffleBear.file.dto.FileCommonDto;
import com.example.WaffleBear.file.manage.dto.FileManageDto;
import com.example.WaffleBear.file.service.FileThumbnailQueryService;
import com.example.WaffleBear.file.service.FileUpDownloadService;
import com.example.WaffleBear.file.service.TrackedDownloadService;
import com.example.WaffleBear.user.model.AuthUserDetails;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 폴더 만들기: 키가 없으면 예전 동작 그대로, 다시 준 응답에는 Idempotent-Replayed 헤더. */
class FileManageControllerIdempotencyTest {

    private final FileUpDownloadService fileUpDownloadService = mock(FileUpDownloadService.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final FileManageController controller = new FileManageController(
            new FileManageService(fileUpDownloadService, idempotencyService),
            mock(FileThumbnailQueryService.class), mock(TrackedDownloadService.class));

    private final AuthUserDetails user = AuthUserDetails.builder().idx(42L).build();
    private final FileManageDto.FolderReq request = new FileManageDto.FolderReq("reports", 3L);
    private final FileCommonDto.FileListItemRes folder = FileCommonDto.FileListItemRes.builder().idx(9L).build();

    @Test
    void withoutKeyBehavesAsBefore() {
        when(fileUpDownloadService.createFolder(42L, request)).thenReturn(folder);

        ResponseEntity<FileCommonDto.FileListItemRes> response = controller.createFolder(user, request, null);

        assertThat(response.getBody()).isSameAs(folder);
        assertThat(response.getHeaders().containsKey(IdempotencyService.REPLAYED_HEADER)).isFalse();
        verifyNoInteractions(idempotencyService);
    }

    @Test
    void replayedResponseIsMarked() {
        when(idempotencyService.fingerprint("reports", 3L)).thenReturn("[\"reports\",3]");
        when(idempotencyService.execute(eq(42L), eq("file.folder.create"), eq(" key-1 "), eq("[\"reports\",3]"),
                eq(FileCommonDto.FileListItemRes.class), any()))
                .thenReturn(new IdempotencyService.Result<>(folder, true));

        ResponseEntity<FileCommonDto.FileListItemRes> response = controller.createFolder(user, request, " key-1 ");

        assertThat(response.getBody()).isSameAs(folder);
        assertThat(response.getHeaders().getFirst(IdempotencyService.REPLAYED_HEADER)).isEqualTo("true");
        // 키 다듬기·검사는 IdempotencyService.parseKey가 한다 (빈 값·sf-string 포함)
        verify(idempotencyService).execute(eq(42L), eq("file.folder.create"), eq(" key-1 "), eq("[\"reports\",3]"),
                eq(FileCommonDto.FileListItemRes.class), any());
    }

    /** 빈 헤더는 '키 없음'이 아니다. 보호 없이 실행하지 않고 서비스의 키 검사(400)로 보낸다. */
    @Test
    void emptyHeaderIsNotTreatedAsNoKey() {
        when(idempotencyService.fingerprint("reports", 3L)).thenReturn("fp");
        when(idempotencyService.execute(eq(42L), eq("file.folder.create"), eq(""), eq("fp"),
                eq(FileCommonDto.FileListItemRes.class), any()))
                .thenReturn(new IdempotencyService.Result<>(folder, false));

        controller.createFolder(user, request, "");

        verify(idempotencyService).execute(eq(42L), eq("file.folder.create"), eq(""), eq("fp"),
                eq(FileCommonDto.FileListItemRes.class), any());
        verifyNoInteractions(fileUpDownloadService);
    }
}
