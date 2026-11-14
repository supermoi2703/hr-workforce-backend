package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TimesheetPeriodRepository extends JpaRepository<TimesheetPeriod, UUID> {

    Optional<TimesheetPeriod> findByPeriodMonth(LocalDate periodMonth);

    List<TimesheetPeriod> findByPeriodMonthBetweenOrderByPeriodMonth(LocalDate from, LocalDate to);
}
