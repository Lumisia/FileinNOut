package com.example.WaffleBear.file.upload.storage;

/** 저장소 호출이 실패했다(없는 객체가 아니라 접속·권한·서버 오류). 다시 시도할 수 있다. */
public class StorageUnavailableException extends RuntimeException {

    public StorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
