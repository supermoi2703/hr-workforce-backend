package com.hrmworkforce.backend.modules.announcement.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.announcement.enums.CategoryColor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Loại bài bảng tin: một tên, một màu nhạt. Không xóa, chỉ ngừng dùng: bài cũ vẫn giữ loại cũ. */
@Getter
@Setter
@Entity
@Table(name = "announcement_categories")
public class AnnouncementCategory extends BaseEntity {

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    /** Tên tiếng Anh, không bắt buộc: giao diện tiếng Anh dùng tên này, chưa có thì dùng `name`. */
    @Column(name = "name_en", length = 50)
    private String nameEn;

    @Enumerated(EnumType.STRING)
    @Column(name = "color", nullable = false, length = 20)
    private CategoryColor color;

    /** Số nhỏ hiện trước. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}
