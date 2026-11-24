package com.hrmworkforce.backend.modules.kpi.repository;

import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KpiPeriodRepository extends JpaRepository<KpiPeriod, UUID> {

    Optional<KpiPeriod> findByPeriodMonth(LocalDate periodMonth);

    // select ... for update: chuyển giai đoạn, khóa, mở khóa và lần tính máy (cũng for update) chờ nhau.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from KpiPeriod p where p.periodMonth = :month")
    Optional<KpiPeriod> lockByPeriodMonth(LocalDate month);

    List<KpiPeriod> findByPeriodMonthBetweenOrderByPeriodMonth(LocalDate from, LocalDate to);

    List<KpiPeriod> findByStatusNotAndPeriodMonthLessThanEqual(KpiPeriodStatus status, LocalDate month);
}
