package com.hrmworkforce.backend.modules.announcement.dto;

import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementStatus;
import com.hrmworkforce.backend.modules.announcement.enums.CategoryColor;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO của API bảng tin (gom một file vì đều nhỏ). */
public final class AnnouncementDtos {

    private AnnouncementDtos() {
    }

    /**
     * Loại bài gọn, kèm trong mỗi bài.
     *
     * @param nameEn tên tiếng Anh, null nếu chưa có (giao diện tiếng Anh khi đó dùng `name`)
     */
    public record CategoryRef(UUID id, String name, String nameEn, CategoryColor color) {
    }

    /** Bài đã đăng mà người đang đăng nhập được xem, cho module khác đọc nội dung (trợ lý hỏi đáp). */
    public record SearchableAnnouncement(UUID id, String title, String content, String category, String categoryEn,
                                         Instant publishedAt) {
    }

    /**
     * Tạo bài nháp.
     *
     * @param categoryId   loại đang dùng
     * @param coverFileId  ảnh bìa: file loại ANNOUNCEMENT_COVER đã tải xong, do chính người đăng tải lên; null = không có
     * @param officeId     OFFICE: văn phòng nhận; HR văn phòng có thể bỏ trống (mặc định là văn phòng mình). Các loại
     *                     khác phải trống
     * @param departmentId DEPARTMENT: phòng ban nhận; các loại khác phải trống
     */
    public record CreateAnnouncementRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20000) String content,
            @NotNull UUID categoryId,
            UUID coverFileId,
            boolean pinned,
            @NotNull AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId
    ) {
    }

    /**
     * Sửa bài. Gửi trạng thái đầy đủ. Bài đã đăng không đổi được đối tượng nhận (gửi lại đúng đối tượng cũ). Loại và ảnh
     * bìa gửi lại giá trị cũ thì không bị kiểm tra lại (bài mang loại đã ngừng dùng vẫn sửa được); `coverFileId` null =
     * bỏ ảnh.
     *
     * @param version phiên bản đang xem; lệch nghĩa là người khác vừa sửa
     */
    public record UpdateAnnouncementRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20000) String content,
            @NotNull UUID categoryId,
            UUID coverFileId,
            boolean pinned,
            @NotNull AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId,
            @NotNull Long version
    ) {
    }

    /**
     * Một dòng danh sách (không có nội dung đầy đủ).
     *
     * @param excerpt         đoạn đầu của nội dung, đã bỏ ký hiệu Markdown
     * @param audienceName    tên văn phòng / phòng ban nhận; null khi COMPANY
     * @param publishedByName tên người đăng; null với nháp
     * @param coverUrl        link xem ảnh bìa, sống vài phút (kho riêng tư); null khi không có ảnh hoặc kho lỗi
     */
    public record AnnouncementItem(
            UUID id,
            String title,
            String excerpt,
            CategoryRef category,
            AnnouncementStatus status,
            boolean pinned,
            AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId,
            String audienceName,
            UUID coverFileId,
            String coverUrl,
            Instant publishedAt,
            String publishedByName,
            Instant updatedAt
    ) {
    }

    /**
     * Một khối loại ở trang chủ bảng tin.
     *
     * @param total tổng số bài đã đăng của loại này mà người xem được xem (để hiện "Xem tất cả")
     * @param items tối đa `perCategory` bài, ghim trước rồi mới nhất trước
     */
    public record BoardSection(CategoryRef category, long total, List<AnnouncementItem> items) {
    }

    /**
     * Trang chủ bảng tin trong một lần gọi.
     *
     * @param quickNews bài ghim trước rồi mới nhất, mọi loại (kể cả loại đã ngừng dùng)
     * @param sections  mỗi loại đang dùng có bài người xem được xem một khối, theo thứ tự hiển thị của loại
     */
    public record AnnouncementBoard(List<AnnouncementItem> quickNews, List<BoardSection> sections) {
    }

    /** Chi tiết một bài, kèm version để sửa. */
    public record AnnouncementDetail(
            UUID id,
            String title,
            String content,
            CategoryRef category,
            AnnouncementStatus status,
            boolean pinned,
            AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId,
            String audienceName,
            UUID coverFileId,
            String coverUrl,
            Instant publishedAt,
            String publishedByName,
            Instant createdAt,
            Instant updatedAt,
            Long version
    ) {
    }

    // ===== Loại bài =====

    /**
     * @param nameEn    tên tiếng Anh, không bắt buộc (rỗng hoặc toàn khoảng trắng coi như không có)
     * @param sortOrder số nhỏ hiện trước
     */
    public record CreateCategoryRequest(
            @NotBlank @Size(max = 50) String name,
            @Size(max = 50) String nameEn,
            @NotNull CategoryColor color,
            int sortOrder
    ) {
    }

    public record UpdateCategoryRequest(
            @NotBlank @Size(max = 50) String name,
            @Size(max = 50) String nameEn,
            @NotNull CategoryColor color,
            int sortOrder,
            @NotNull Long version
    ) {
    }

    public record CategoryDetail(
            UUID id,
            String name,
            String nameEn,
            CategoryColor color,
            int sortOrder,
            boolean active,
            Long version
    ) {
    }
}
