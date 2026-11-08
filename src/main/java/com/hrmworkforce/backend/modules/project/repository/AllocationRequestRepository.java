package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.AllocationRequest;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface AllocationRequestRepository extends JpaRepository<AllocationRequest, UUID> {

    List<AllocationRequest> findByProjectIdAndStatus(UUID projectId, AllocationRequestStatus status);

    List<AllocationRequest> findTop100ByProjectIdOrderByCreatedAtDesc(UUID projectId);

    List<AllocationRequest> findByEmployeeIdAndStatus(UUID employeeId, AllocationRequestStatus status);

    /** Đề xuất của một người, ở trạng thái {@code status}, giao với [from, to]. */
    @Query("""
            select r from AllocationRequest r
            where r.employeeId = :employeeId and r.status = :status
              and r.fromDate <= :to and (r.toDate is null or r.toDate >= :from)
            order by r.fromDate
            """)
    List<AllocationRequest> findOverlapping(@Param("employeeId") UUID employeeId,
                                            @Param("status") AllocationRequestStatus status,
                                            @Param("from") LocalDate from, @Param("to") LocalDate to);
}
