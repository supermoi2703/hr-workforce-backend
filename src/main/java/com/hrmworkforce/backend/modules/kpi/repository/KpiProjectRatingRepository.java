package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiProjectRating;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface KpiProjectRatingRepository extends JpaRepository<KpiProjectRating, UUID> {

    List<KpiProjectRating> findByPeriodIdAndEmployeeIdIn(UUID periodId, Collection<UUID> employeeIds);
}
