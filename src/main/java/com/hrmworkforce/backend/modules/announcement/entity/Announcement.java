package com.hrmworkforce.backend.modules.announcement.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Bài đăng bảng tin nội bộ. Nội dung là Markdown thô, không lọc ở backend. */
@Getter
@Setter
@Entity
@Table(name = "announcements")
public class Announcement extends BaseEntity {

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "content", nullable = false)
    private String content;

    /** Loại bài (announcement_categories). Loại đã ngừng dùng vẫn giữ nguyên ở bài cũ. */
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    /** Ảnh bìa (stored_files, loại ANNOUNCEMENT_COVER); null = không có. Kho riêng tư nên không lưu URL. */
    @Column(name = "cover_file_id")
    private UUID coverFileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AnnouncementStatus status;

    @Column(name = "pinned", nullable = false)
    private boolean pinned;

    @Enumerated(EnumType.STRING)
    @Column(name = "audience_type", nullable = false, length = 20)
    private AnnouncementAudience audienceType;

    /** Chỉ có khi audienceType = OFFICE. */
    @Column(name = "office_id")
    private UUID officeId;

    /** Chỉ có khi audienceType = DEPARTMENT. */
    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** User id của người bấm Đăng. */
    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "removed_at")
    private Instant removedAt;
}
