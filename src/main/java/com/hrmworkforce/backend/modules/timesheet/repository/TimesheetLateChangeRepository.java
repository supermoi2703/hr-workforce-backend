package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetLateChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TimesheetLateChangeRepository extends JpaRepository<TimesheetLateChange, UUID> {

    List<TimesheetLateChange> findTop500ByPeriodIdOrderByWorkDateAscCreatedAtAscIdAsc(UUID periodId);

    List<TimesheetLateChange> findTop500ByPeriodIdAndConsumedPayrollPeriodIsNullOrderByWorkDateAscCreatedAtAscIdAsc(
            UUID periodId);
}
