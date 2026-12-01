package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TaskAttachmentDtos {

    private TaskAttachmentDtos() {
    }

    // fileId: file đã tải xong qua /api/files (loại TASK_ATTACHMENT) do chính người gọi tải lên.
    public record AttachRequest(@NotNull UUID fileId) {
    }

    // url: link xem / tải có hạn 10 phút, null khi kho chưa cấu hình hoặc lỗi.
    public record AttachmentResponse(UUID id, UUID fileId, String fileName, String contentType, long sizeBytes,
                                     Person uploadedBy, Instant createdAt, String url) {
    }

    // canManage: người xem được thêm / xóa file (người giao việc hoặc PM, dự án chưa đóng).
    public record AttachmentList(boolean canManage, int maxFiles, long maxSizeBytes, List<AttachmentResponse> items) {
    }
}
