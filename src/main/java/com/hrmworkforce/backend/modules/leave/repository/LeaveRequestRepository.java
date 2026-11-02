package com.hrmworkforce.backend.modules.leave.repository;

import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID> {

    // Đơn của một người có khoảng ngày chạm [from, to], theo các trạng thái cho trước.
    @Query("""
            select r from LeaveRequest r
            where r.employeeId = :employeeId and r.status in :statuses
              and r.startDate <= :to and r.endDate >= :from
            """)
    List<LeaveRequest> findOverlapping(@Param("employeeId") UUID employeeId, @Param("from") LocalDate from,
                                       @Param("to") LocalDate to,
                                       @Param("statuses") Collection<LeaveRequestStatus> statuses);

    // Đơn của nhiều người chạm [from, to] (bảng công cả đội).
    @Query("""
            select r from LeaveRequest r
            where r.employeeId in :employeeIds and r.status in :statuses
              and r.startDate <= :to and r.endDate >= :from
            """)
    List<LeaveRequest> findOverlapping(@Param("employeeIds") Collection<UUID> employeeIds,
                                       @Param("from") LocalDate from, @Param("to") LocalDate to,
                                       @Param("statuses") Collection<LeaveRequestStatus> statuses);

    List<LeaveRequest> findTop50ByEmployeeIdOrderByStartDateDesc(UUID employeeId);
}
