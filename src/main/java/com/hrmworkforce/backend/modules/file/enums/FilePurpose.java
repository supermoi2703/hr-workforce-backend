package com.hrmworkforce.backend.modules.file.enums;

import lombok.Getter;

import java.util.Map;
import java.util.Set;

/*
 Mục đích của file: quyết định thư mục trên kho, loại file được nhận, dung lượng tối đa và ai được tải lên.
 Module mới cần lưu file thì thêm một giá trị ở đây (kèm cập nhật README của module file).
 Giới hạn dung lượng là giới hạn kỹ thuật, không phải quy định nghiệp vụ; chỉnh khi có số liệu thật.
 */
@Getter
public enum FilePurpose {

    // Ảnh chấm công đã được backend thu nhỏ (khoảng 320px). Chỉ backend ghi, trình duyệt không tự tải lên.
    CHECKIN_PHOTO("attendance/checkin", false, Set.of("image/webp", "image/jpeg"), 512 * Sizes.KB),

    // Ảnh mẫu lúc HR đăng ký khuôn mặt (ảnh vuông quanh mặt). Giữ để người xem và để tính lại embedding khi đổi model.
    FACE_ENROLLMENT("face/enrollment", false, Set.of("image/webp", "image/jpeg"), 512 * Sizes.KB),

    // Đính kèm của đơn từ (giấy khám bệnh...). Trình duyệt tải lên qua presigned URL.
    LEAVE_ATTACHMENT("leave/attachments", true, Set.of("application/pdf", "image/jpeg", "image/png"), 5 * Sizes.MB),

    // Ảnh bìa của bài bảng tin (module announcement). Trình duyệt tải lên; module announcement kiểm tra người đăng
    // và chỉ ký link xem cho người thuộc đối tượng nhận của bài.
    ANNOUNCEMENT_COVER("announcement/covers", true, Set.of("image/webp", "image/jpeg", "image/png"), 5 * Sizes.MB),

    // Ảnh đại diện (module employee). Frontend cắt vuông và thu nhỏ còn 256px trước khi tải; ai xem được hồ sơ thì
    // module employee ký link xem.
    AVATAR("employee/avatars", true, Set.of("image/webp", "image/jpeg", "image/png"), Sizes.MB),

    // File đính kèm của task (module project). Trình duyệt tải lên; module project kiểm tra người gắn file và chỉ ký
    // link xem cho người xem được task. Windows báo zip là application/x-zip-compressed nên nhận cả hai.
    TASK_ATTACHMENT("project/attachments", true, Set.of(
            "image/png", "image/jpeg", "image/webp", "image/gif", "application/pdf",
            "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/plain", "text/csv", "application/zip", "application/x-zip-compressed"), 10 * Sizes.MB);

    private static final Map<String, String> EXTENSIONS = Map.ofEntries(
            Map.entry("image/webp", "webp"),
            Map.entry("image/jpeg", "jpg"),
            Map.entry("image/png", "png"),
            Map.entry("image/gif", "gif"),
            Map.entry("application/pdf", "pdf"),
            Map.entry("application/msword", "doc"),
            Map.entry("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
            Map.entry("application/vnd.ms-excel", "xls"),
            Map.entry("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
            Map.entry("application/vnd.ms-powerpoint", "ppt"),
            Map.entry("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"),
            Map.entry("text/plain", "txt"),
            Map.entry("text/csv", "csv"),
            Map.entry("application/zip", "zip"),
            Map.entry("application/x-zip-compressed", "zip"));

    // Tiền tố khóa object, không có dấu "/" ở cuối.
    private final String keyPrefix;
    // true: trình duyệt được xin presigned URL để tải lên; false: chỉ backend ghi.
    private final boolean clientUpload;
    private final Set<String> allowedContentTypes;
    private final long maxSizeBytes;

    FilePurpose(String keyPrefix, boolean clientUpload, Set<String> allowedContentTypes, long maxSizeBytes) {
        this.keyPrefix = keyPrefix;
        this.clientUpload = clientUpload;
        this.allowedContentTypes = allowedContentTypes;
        this.maxSizeBytes = maxSizeBytes;
    }

    public boolean allows(String contentType) {
        return contentType != null && allowedContentTypes.contains(contentType);
    }

    // Đuôi file theo content type (đã kiểm tra bằng #allows).
    public static String extensionOf(String contentType) {
        return EXTENSIONS.getOrDefault(contentType, "bin");
    }

    private static final class Sizes {
        static final long KB = 1024;
        static final long MB = 1024 * KB;
    }
}
