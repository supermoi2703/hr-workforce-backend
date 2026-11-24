package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface KpiPeriodRepository extends JpaRepository<KpiPeriod, UUID> {

    Optional<KpiPeriod> findByPeriodMonth(LocalDate periodMonth);
}
