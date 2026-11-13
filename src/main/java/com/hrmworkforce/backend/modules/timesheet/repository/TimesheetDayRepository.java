package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetDay;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TimesheetDayRepository extends JpaRepository<TimesheetDay, UUID> {

    List<TimesheetDay> findByEmployeeIdInAndWorkDateBetweenOrderByWorkDate(Collection<UUID> employeeIds,
                                                                          LocalDate from, LocalDate to);

    // Mã nhân viên có dòng của một ngày với trạng thái thuộc danh sách và công còn null, tức chưa ai quyết (cho
    // missingCheckouts; Q7). Ngày đã quyết hoặc đã sửa công có công khác null nên tự rơi ra.
    @Query("select distinct d.employeeId from TimesheetDay d where d.workDate = :day and d.status in :statuses"
            + " and d.paidUnits is null")
    List<UUID> findEmployeeIdsByWorkDateAndStatusIn(@Param("day") LocalDate day,
                                                    @Param("statuses") Collection<TimesheetStatus> statuses);
}
