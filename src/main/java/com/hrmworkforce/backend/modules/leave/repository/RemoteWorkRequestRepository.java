package com.hrmworkforce.backend.modules.leave.repository;

import com.hrmworkforce.backend.modules.leave.entity.RemoteWorkRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RemoteWorkRequestRepository extends JpaRepository<RemoteWorkRequest, UUID> {

    @Query("""
            select r from RemoteWorkRequest r
            where r.employeeId in :employeeIds and r.status in :statuses
              and r.workDate between :from and :to
            """)
    List<RemoteWorkRequest> findInRange(@Param("employeeIds") Collection<UUID> employeeIds,
                                        @Param("from") LocalDate from, @Param("to") LocalDate to,
                                        @Param("statuses") Collection<LeaveRequestStatus> statuses);

    List<RemoteWorkRequest> findTop50ByEmployeeIdOrderByWorkDateDesc(UUID employeeId);
}
