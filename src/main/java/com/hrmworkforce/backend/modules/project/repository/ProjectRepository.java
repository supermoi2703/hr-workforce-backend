package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    boolean existsByCode(String code);

    Optional<Project> findByCode(String code);

    // all = true: người được xem mọi dự án. Lọc "của tôi" dùng cùng điều kiện với người thường.
    @Query("""
            select p from Project p
            where (:all = true or p.ownerEmployeeId = :me or p.id in (
                    select m.projectId from ProjectMember m where m.employeeId = :me and m.leftOn is null))
              and (:anyStatus = true or p.status = :status)
              and (lower(p.code) like :pattern or lower(p.name) like :pattern)
            """)
    Page<Project> search(@Param("all") boolean all, @Param("me") UUID me, @Param("anyStatus") boolean anyStatus,
                         @Param("status") ProjectStatus status, @Param("pattern") String pattern, Pageable pageable);

    // Cấp số việc nguyên tử để tạo đồng thời không trùng, và không đụng @Version của dự án.
    @Query(value = "UPDATE projects SET next_task_no = next_task_no + 1 WHERE id = :id RETURNING next_task_no",
            nativeQuery = true)
    int nextTaskNumber(@Param("id") UUID id);
}
