package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiReviewTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface KpiReviewTaskRepository extends JpaRepository<KpiReviewTask, UUID> {

    List<KpiReviewTask> findByReviewIdOrderByBaselineDueDateAscTaskKeyAsc(UUID reviewId);
}
