package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.payroll.entity.PerformanceRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PerformanceRateRepository extends JpaRepository<PerformanceRate, UUID> {

    List<PerformanceRate> findByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(LocalDate date);

    List<PerformanceRate> findAllByOrderByLevelAscPositionIdAscEffectiveFromDesc();

    Optional<PerformanceRate> findFirstByLevelAndPositionIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
            EmployeeLevel level, UUID positionId, LocalDate date);
}
