package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Dự án. PM không lưu ở đây: PM là một dòng {@link ProjectMember} vì vai trò có hiệu lực theo ngày.
 */
@Getter
@Setter
@Entity
@Table(name = "projects")
public class Project extends BaseEntity {

    @Column(name = "code", nullable = false, updatable = false, length = 10)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private ProjectType type;

    @Column(name = "billable", nullable = false)
    private boolean billable;

    @Column(name = "owner_department_id", nullable = false)
    private UUID ownerDepartmentId;

    @Column(name = "office_id", nullable = false)
    private UUID officeId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** Ngày kết thúc dự kiến; null = chưa xác định. */
    @Column(name = "end_date")
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private ProjectStatus status = ProjectStatus.ACTIVE;

    @Column(name = "closed_on")
    private LocalDate closedOn;

    /** Người chỉ định PM gần nhất; null nếu Admin chưa gắn hồ sơ làm thay. */
    @Column(name = "appointed_by_employee_id")
    private UUID appointedByEmployeeId;

    // Bật Backlog và Sprint; tắt là làm liên tục kiểu Kanban. Đổi được về sau, dữ liệu việc không đổi.
    @Column(name = "sprint_enabled", nullable = false)
    private boolean sprintEnabled;

    public boolean isClosed() {
        return status == ProjectStatus.CLOSED;
    }
}
