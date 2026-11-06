package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.Project;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID>, JpaSpecificationExecutor<Project> {

    // Cấp số việc nguyên tử để tạo đồng thời không trùng, và không đụng @Version của dự án.
    @org.springframework.data.jpa.repository.Query(
            value = "UPDATE projects SET next_task_no = next_task_no + 1 WHERE id = :id RETURNING next_task_no",
            nativeQuery = true)
    int nextTaskNumber(@org.springframework.data.repository.query.Param("id") UUID id);

    boolean existsByCode(String code);

    Optional<Project> findByCode(String code);

    /** Khóa dòng dự án cho mọi thao tác ghi: hai người đổi PM hoặc thêm quan sát cùng lúc phải chạy lần lượt. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.id = :id")
    Optional<Project> findForUpdate(@Param("id") UUID id);
}
