package com.example.WaffleBear.file.manage;

import com.example.WaffleBear.common.idempotency.IdempotencyService;
import com.example.WaffleBear.file.dto.FileCommonDto;
import com.example.WaffleBear.file.manage.dto.FileManageDto;
import com.example.WaffleBear.file.service.FileUpDownloadService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FileManageService {

    static final String CREATE_FOLDER_OPERATION = "file.folder.create";

    private final FileUpDownloadService fileUpDownloadService;
    private final IdempotencyService idempotencyService;

    public List<FileCommonDto.FileListItemRes> list(Long userIdx) {
        return fileUpDownloadService.fileList(userIdx);
    }

    public FileCommonDto.FileListPageRes listPage(Long userIdx, FileManageDto.ListPageReq request) {
        return fileUpDownloadService.fileListPage(userIdx, request);
    }

    public FileCommonDto.FileListItemRes createFolder(Long userIdx, FileManageDto.FolderReq request) {
        return fileUpDownloadService.createFolder(userIdx, request);
    }

    /**
     * 폴더 만들기를 Idempotency-Key 기준으로 한 번만 실행한다. 헤더가 없으면 예전과 똑같이 바로 실행한다(옛 클라이언트 호환).
     * 같은 키 재요청: 끝났으면 저장한 응답을 다시 주고, 처리 중이면 409, 내용이 다르면 422.
     */
    public IdempotencyService.Result<FileCommonDto.FileListItemRes> createFolder(
            Long userIdx, FileManageDto.FolderReq request, String idempotencyKey) {
        if (idempotencyKey == null) {
            return IdempotencyService.Result.fresh(createFolder(userIdx, request));
        }
        // 빈 헤더는 "키 없음"이 아니라 잘못된 키(400): 보호를 원한 요청을 조용히 보호 없이 처리하지 않는다
        // 지문은 형식을 보존한 JSON 배열: 폴더 이름 "null"과 값 없음(null)이 같은 지문이 되지 않는다
        String fingerprint = request == null
                ? idempotencyService.fingerprint((Object) null)
                : idempotencyService.fingerprint(request.getFolderName(), request.getParentId());
        return idempotencyService.execute(userIdx, CREATE_FOLDER_OPERATION, idempotencyKey, fingerprint,
                FileCommonDto.FileListItemRes.class, () -> fileUpDownloadService.createFolder(userIdx, request));
    }

    public FileCommonDto.FileActionRes moveToTrash(Long userIdx, Long fileIdx) {
        return fileUpDownloadService.moveToTrash(userIdx, fileIdx);
    }

    public FileCommonDto.FileActionRes restoreFromTrash(Long userIdx, Long fileIdx) {
        return fileUpDownloadService.restoreFromTrash(userIdx, fileIdx);
    }

    public FileCommonDto.FileActionRes deletePermanently(Long userIdx, Long fileIdx) {
        return fileUpDownloadService.deletePermanently(userIdx, fileIdx);
    }

    public FileCommonDto.FileActionRes clearTrash(Long userIdx) {
        return fileUpDownloadService.clearTrash(userIdx);
    }

    public FileCommonDto.FileActionRes moveToFolder(Long userIdx, Long fileIdx, Long targetParentId) {
        return fileUpDownloadService.moveToFolder(userIdx, fileIdx, targetParentId);
    }

    public FileCommonDto.FileListItemRes renameFolder(Long userIdx, Long folderIdx, String folderName) {
        return fileUpDownloadService.renameFolder(userIdx, folderIdx, folderName);
    }

    public FileCommonDto.FileActionRes moveFilesToFolder(Long userIdx, List<Long> fileIdxList, Long targetParentId) {
        return fileUpDownloadService.moveFilesToFolder(userIdx, fileIdxList, targetParentId);
    }

    public FileCommonDto.FileActionRes restoreFilesFromTrash(Long userIdx, List<Long> fileIdxList) {
        return fileUpDownloadService.restoreFilesFromTrash(userIdx, fileIdxList);
    }

    public FileCommonDto.FileDownloadDescriptor downloadFile(Long userIdx, Long fileIdx) {
        return fileUpDownloadService.downloadFile(userIdx, fileIdx);
    }

    public String getDownloadUrl(Long userIdx, Long fileIdx) {
        return fileUpDownloadService.getDownloadUrl(userIdx, fileIdx);
    }
}
