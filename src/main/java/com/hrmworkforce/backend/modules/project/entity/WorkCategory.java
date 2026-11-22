package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.WorkPhase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Nhóm công việc (mẫu việc dùng chung cả công ty): giờ mặc định và kỹ năng gợi ý khi tạo việc. Khác TaskType
 * (STORY/TASK/BUG). Không xóa, chỉ ngừng dùng vì việc cũ còn trỏ tới.
 */
@Getter
@Setter
@Entity
@Table(name = "work_categories")
public class WorkCategory extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "phase", nullable = false, length = 30)
    private WorkPhase phase;

    @Column(name = "default_minutes", nullable = false)
    private int defaultMinutes;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}
