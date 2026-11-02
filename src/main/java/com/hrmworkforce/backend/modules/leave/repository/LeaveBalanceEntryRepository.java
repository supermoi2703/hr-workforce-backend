package com.hrmworkforce.backend.modules.leave.repository;

import com.hrmworkforce.backend.modules.leave.entity.LeaveBalanceEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LeaveBalanceEntryRepository extends JpaRepository<LeaveBalanceEntry, UUID> {

    List<LeaveBalanceEntry> findByEmployeeIdAndLeaveYearOrderByCreatedAtAsc(UUID employeeId, int leaveYear);
}
