package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

// File đính kèm của task: trỏ tới stored_files (module file), chép sẵn tên / loại / dung lượng để hiện danh sách.
@Getter
@Setter
@Entity
@Table(name = "work_item_attachments")
public class TaskAttachment extends BaseEntity {

    @Column(name = "work_item_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "file_id", nullable = false, updatable = false)
    private UUID fileId;

    @Column(name = "uploaded_by_employee_id", updatable = false)
    private UUID uploadedByEmployeeId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;
}
