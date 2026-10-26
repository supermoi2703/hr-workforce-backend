package com.hrmworkforce.backend.modules.file.dto.response;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/*
 Trình duyệt gửi PUT uploadUrl với đúng headers và nội dung file, rồi gọi
 POST /api/files/{fileId}/complete.
 */
public record UploadUrlResponse(
        UUID fileId,
        URI uploadUrl,
        String method,
        Map<String, String> headers,
        Instant expiresAt
) {
}
