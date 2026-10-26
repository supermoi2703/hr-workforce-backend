package com.hrmworkforce.backend.infrastructure.storage;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;

import java.time.Duration;
import java.util.Optional;

/*
 Dùng khi app.storage.enabled=false: app vẫn chạy, mọi thao tác file trả 503 STORAGE_UNAVAILABLE.
 */
public class DisabledObjectStorage implements ObjectStorage {

    private static final String MESSAGE = "File storage is not configured (app.storage.enabled=false)";

    @Override
    public void put(String key, byte[] content, String contentType) {
        throw disabled();
    }

    @Override
    public PresignedUpload presignUpload(String key, String contentType, long contentLength, Duration ttl) {
        throw disabled();
    }

    @Override
    public PresignedDownload presignDownload(String key, Duration ttl) {
        throw disabled();
    }

    @Override
    public Optional<ObjectInfo> head(String key) {
        throw disabled();
    }

    @Override
    public void delete(String key) {
        throw disabled();
    }

    private static BusinessException disabled() {
        return new BusinessException(ErrorCode.STORAGE_UNAVAILABLE, MESSAGE);
    }
}
