package com.hrmworkforce.backend.modules.file.dto.request;

import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/*
 Xin presigned URL để trình duyệt tự tải file lên kho.

 @param fileName    tên file người dùng chọn, chỉ để hiển thị
 @param contentType phải thuộc danh sách cho phép của purpose; được ký vào URL
 @param sizeBytes   dung lượng chính xác của file; được ký vào URL (Content-Length)
 */
public record CreateUploadUrlRequest(
        @NotNull FilePurpose purpose,
        @NotBlank @Size(max = 255) String fileName,
        @NotBlank @Size(max = 100) String contentType,
        @Positive long sizeBytes
) {
}
