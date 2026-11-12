package com.hrmworkforce.backend.modules.announcement.dto;

import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementCategory;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** DTO của API bảng tin (gom một file vì đều nhỏ). */
public final class AnnouncementDtos {

    private AnnouncementDtos() {
    }

    /**
     * Tạo bài nháp.
     *
     * @param officeId     OFFICE: văn phòng nhận; HR văn phòng có thể bỏ trống (mặc định là văn phòng mình). Các loại
     *                     khác phải trống
     * @param departmentId DEPARTMENT: phòng ban nhận; các loại khác phải trống
     */
    public record CreateAnnouncementRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20000) String content,
            @NotNull AnnouncementCategory category,
            boolean pinned,
            @NotNull AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId
    ) {
    }

    /**
     * Sửa bài. Gửi trạng thái đầy đủ. Bài đã đăng không đổi được đối tượng nhận (gửi lại đúng đối tượng cũ).
     *
     * @param version phiên bản đang xem; lệch nghĩa là người khác vừa sửa
     */
    public record UpdateAnnouncementRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 20000) String content,
            @NotNull AnnouncementCategory category,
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
     */
    public record AnnouncementItem(
            UUID id,
            String title,
            String excerpt,
            AnnouncementCategory category,
            AnnouncementStatus status,
            boolean pinned,
            AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId,
            String audienceName,
            Instant publishedAt,
            String publishedByName,
            Instant updatedAt
    ) {
    }

    /** Chi tiết một bài, kèm version để sửa. */
    public record AnnouncementDetail(
            UUID id,
            String title,
            String content,
            AnnouncementCategory category,
            AnnouncementStatus status,
            boolean pinned,
            AnnouncementAudience audienceType,
            UUID officeId,
            UUID departmentId,
            String audienceName,
            Instant publishedAt,
            String publishedByName,
            Instant createdAt,
            Instant updatedAt,
            Long version
    ) {
    }
}
