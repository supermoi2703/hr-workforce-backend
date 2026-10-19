package com.hrmworkforce.backend.modules.file.dto.response;

import java.net.URI;
import java.time.Instant;

// URL đọc file có hạn ngắn; dùng trực tiếp làm src của thẻ img hoặc link tải.
public record DownloadUrlResponse(URI url, Instant expiresAt) {
}
