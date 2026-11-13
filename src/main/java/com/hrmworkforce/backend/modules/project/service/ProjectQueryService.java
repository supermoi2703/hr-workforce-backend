package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Service public của module dự án cho module khác (nghỉ phép, worklog, dashboard). Id nhân viên là {@code employees.id}.
 * Id không tồn tại → rỗng, không ném lỗi. Không lọc theo người đang đăng nhập.
 */
public interface ProjectQueryService {

    Optional<ProjectSummary> find(UUID projectId);

    /** Nhiều dự án một lần (dashboard: cờ tính phí). Id không tồn tại bị bỏ qua. */
    List<ProjectSummary> findAll(Collection<UUID> projectIds);

    /** PM của dự án trong ngày {@code day}. */
    Optional<UUID> projectManagerOn(UUID projectId, LocalDate day);

    /**
     * PM của các dự án còn chạy mà nhân viên là thành viên trong khoảng [from, to]: người theo dõi đơn nghỉ
     * ({@code docs/policies/approval.md} 2.3). Không gồm chính nhân viên đó; người quan sát không tính là thành viên.
     */
    Set<UUID> activeProjectManagersOf(UUID employeeId, LocalDate from, LocalDate to);
}
