package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiReviewTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface KpiReviewTaskRepository extends JpaRepository<KpiReviewTask, UUID> {

    List<KpiReviewTask> findByReviewIdOrderByBaselineDueDateAscTaskKeyAsc(UUID reviewId);

    // Task đã tính của mọi người trong kỳ (danh sách người PM cần chấm).
    @Query("select t from KpiReviewTask t where t.reviewId in (select r.id from KpiReview r where r.periodId = :periodId)")
    List<KpiReviewTask> findByPeriodId(UUID periodId);

    // Người đó có task được tính ở dự án này trong kỳ (PM chỉ chấm người như vậy).
    @Query("""
            select count(t) > 0 from KpiReviewTask t, KpiReview r
            where r.id = t.reviewId and r.periodId = :periodId and r.employeeId = :employeeId and t.projectId = :projectId
            """)
    boolean countedIn(UUID periodId, UUID employeeId, UUID projectId);
}
