package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetLateChange;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TimesheetLateChangeRepository extends JpaRepository<TimesheetLateChange, UUID> {

    // allEmployees = true thì bỏ qua employeeIds (người xem có phạm vi toàn công ty).
    @Query("""
            select c from TimesheetLateChange c
            where c.periodId = :periodId
              and (:unconsumedOnly = false or c.consumedPayrollPeriod is null)
              and (:allEmployees = true or c.employeeId in :employeeIds)
            order by c.workDate, c.createdAt, c.id
            """)
    List<TimesheetLateChange> list(UUID periodId, boolean unconsumedOnly, boolean allEmployees,
                                   Collection<UUID> employeeIds, Limit limit);
}
