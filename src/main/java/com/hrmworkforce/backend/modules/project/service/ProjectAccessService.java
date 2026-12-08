package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.response.ProjectCreateScopeResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Trục quyền thứ ba của hệ thống: người này làm được gì trên dự án X. Bổ sung cho permission (role) và
 * {@code DataScopeService} (sơ đồ tổ chức), vì dự án cắt ngang sơ đồ tổ chức. Module khác (worklog) dùng interface này.
 */
public interface ProjectAccessService {

    /** Vai trò có hiệu lực đúng ngày {@code day}: dùng khi hành động gắn với một ngày (log giờ). */
    Optional<ProjectRole> roleOf(UUID projectId, UUID employeeId, LocalDate day);

    /** Người đang đăng nhập được làm hành động này không. Dự án không tồn tại → {@code false}. */
    boolean can(UUID projectId, ProjectAction action);

    /**
     * @throws com.hrmworkforce.backend.common.exception.BusinessException PROJECT_NOT_FOUND, hoặc
     *                                                                     PROJECT_ACTION_FORBIDDEN (403)
     */
    void require(UUID projectId, ProjectAction action);

    /** Các hành động người đang đăng nhập được làm trên dự án. */
    Set<ProjectAction> allowedActions(UUID projectId);

    /**
     * Các dự án (trong {@code projects}) mà người đang đăng nhập được làm ít nhất một hành động trong {@code actions}:
     * cho danh sách, số truy vấn cố định, không lặp theo dự án.
     */
    Set<UUID> allowedAmong(Collection<Project> projects, ProjectAction... actions);

    /** Phòng người đang đăng nhập được tạo dự án. */
    ProjectCreateScopeResponse createScope();
}
