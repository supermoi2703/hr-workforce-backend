package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KpiReviewRepository extends JpaRepository<KpiReview, UUID> {

    Optional<KpiReview> findByPeriodIdAndEmployeeId(UUID periodId, UUID employeeId);

    List<KpiReview> findByPeriodIdAndEmployeeIdIn(UUID periodId, Collection<UUID> employeeIds);

    List<KpiReview> findByPeriodId(UUID periodId);
}
