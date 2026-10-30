package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetDay;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TimesheetDayRepository extends JpaRepository<TimesheetDay, UUID> {

    List<TimesheetDay> findByEmployeeIdInAndWorkDateBetweenOrderByWorkDate(Collection<UUID> employeeIds,
                                                                          LocalDate from, LocalDate to);
}
