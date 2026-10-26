package com.hrmworkforce.backend.modules.file.dto.response;

import com.hrmworkforce.backend.modules.file.entity.StoredFile;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.enums.FileStatus;

import java.time.Instant;
import java.util.UUID;

// Metadata file trả cho client và cho module khác. Không có khóa object (chi tiết hạ tầng).
public record StoredFileResponse(
        UUID id,
        FilePurpose purpose,
        String originalName,
        String contentType,
        long sizeBytes,
        FileStatus status,
        UUID ownerUserId,
        Instant uploadedAt,
        Instant createdAt
) {

    public static StoredFileResponse from(StoredFile file) {
        return new StoredFileResponse(
                file.getId(),
                file.getPurpose(),
                file.getOriginalName(),
                file.getContentType(),
                file.getSizeBytes(),
                file.getStatus(),
                file.getOwnerUserId(),
                file.getUploadedAt(),
                file.getCreatedAt());
    }
}
