package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    Optional<Task> findByTaskKey(String taskKey);

    List<Task> findByProjectId(UUID projectId);

    /** Việc xong từ {@code since}: chỉ số giao việc tính trong cửa sổ, không tải mọi việc từng xong của dự án. */
    List<Task> findByProjectIdAndStatusAndCompletedAtGreaterThanEqual(UUID projectId, TaskStatus status, Instant since);

    List<Task> findByParentId(UUID parentId);

    List<Task> findBySprintId(UUID sprintId);

    List<Task> findByProjectIdAndAssigneeEmployeeId(UUID projectId, UUID assigneeEmployeeId);

    @Query("""
            select t from Task t
            where t.projectId = :projectId
              and (:anyStatus = true or t.status = :status)
              and (:anyAssignee = true or t.assigneeEmployeeId = :assigneeId)
              and (lower(t.title) like :pattern or lower(t.taskKey) like :pattern)
            """)
    Page<Task> search(@Param("projectId") UUID projectId, @Param("anyStatus") boolean anyStatus,
                      @Param("status") TaskStatus status, @Param("anyAssignee") boolean anyAssignee,
                      @Param("assigneeId") UUID assigneeId, @Param("pattern") String pattern, Pageable pageable);

    // Việc đang mở của nhiều người, trên mọi dự án còn chạy: nguồn tính tải.
    @Query("""
            select t from Task t, Project p
            where t.projectId = p.id and p.status = 'ACTIVE'
              and t.assigneeEmployeeId in :ids and t.status in ('TODO', 'IN_PROGRESS', 'IN_REVIEW')
            """)
    List<Task> openAssignedTo(@Param("ids") Collection<UUID> employeeIds);

    /**
     * Như {@link #openAssignedTo} nhưng bỏ việc đã chia việc con: việc con mang phần việc, cộng cả cha thì tính hai lần
     * (tính tải theo task, README mục 7.2).
     */
    @Query("""
            select t from Task t, Project p
            where t.projectId = p.id and p.status = 'ACTIVE'
              and t.assigneeEmployeeId in :ids and t.status in ('TODO', 'IN_PROGRESS', 'IN_REVIEW')
              and not exists (select c.id from Task c where c.parentId = t.id)
            """)
    List<Task> openLoadAssignedTo(@Param("ids") Collection<UUID> employeeIds);

    @Query("""
            select count(t) as count, t.projectId as projectId from Task t
            where t.projectId in :ids group by t.projectId
            """)
    List<ProjectTaskCount> countByProject(@Param("ids") Collection<UUID> projectIds);

    /**
     * Tiến độ việc của nhiều dự án một lần, cùng luật tab Tổng quan ({@code ProjectInsightService.overview}): bỏ việc đã
     * huỷ và việc chung; quá hạn = còn mở và hạn trước {@code today}. Dự án không có việc thì không có dòng.
     */
    @Query("""
            select t.projectId as projectId, count(t) as total,
                   sum(case when t.status = 'DONE' then 1 else 0 end) as done,
                   sum(case when t.status in ('TODO', 'IN_PROGRESS', 'IN_REVIEW') and t.dueDate < :today
                            then 1 else 0 end) as overdue
            from Task t
            where t.projectId in :ids and t.common = false and t.status <> 'CANCELLED'
            group by t.projectId
            """)
    List<ProjectTaskSummary> summaryByProject(@Param("ids") Collection<UUID> projectIds,
                                              @Param("today") LocalDate today);

    interface ProjectTaskSummary {
        UUID getProjectId();

        long getTotal();

        long getDone();

        long getOverdue();
    }

    interface ProjectTaskCount {
        long getCount();

        UUID getProjectId();
    }

    /** Số việc (mọi trạng thái, mọi dự án) đang gắn từng nhóm công việc; nhóm không có việc thì không có dòng. */
    @Query("""
            select count(t) as count, t.workCategoryId as workCategoryId from Task t
            where t.workCategoryId is not null group by t.workCategoryId
            """)
    List<CategoryTaskCount> countByWorkCategory();

    long countByWorkCategoryId(UUID workCategoryId);

    interface CategoryTaskCount {
        long getCount();

        UUID getWorkCategoryId();
    }
}
