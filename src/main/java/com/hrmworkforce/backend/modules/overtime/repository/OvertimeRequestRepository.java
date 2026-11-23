package com.hrmworkforce.backend.modules.overtime.repository;

import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OvertimeRequestRepository extends JpaRepository<OvertimeRequest, UUID> {

    @Query("""
            select r from OvertimeRequest r
            where r.employeeId in :employeeIds and r.status in :statuses and r.workDate between :from and :to
            order by r.workDate, r.startAt
            """)
    List<OvertimeRequest> findInRange(@Param("employeeIds") Collection<UUID> employeeIds,
                                      @Param("from") LocalDate from, @Param("to") LocalDate to,
                                      @Param("statuses") Collection<OvertimeStatus> statuses);

    List<OvertimeRequest> findByEmployeeIdAndWorkDateBetweenOrderByWorkDateAscStartAtAsc(UUID employeeId,
                                                                                         LocalDate from,
                                                                                         LocalDate to);

    List<OvertimeRequest> findByProjectIdAndWorkDateBetweenOrderByWorkDateAscStartAtAsc(UUID projectId,
                                                                                       LocalDate from, LocalDate to);

    Page<OvertimeRequest> findByWorkDateBetweenAndStatusIn(LocalDate from, LocalDate to,
                                                           Collection<OvertimeStatus> statuses, Pageable pageable);

    Page<OvertimeRequest> findByEmployeeIdInAndWorkDateBetweenAndStatusIn(Collection<UUID> employeeIds,
                                                                          LocalDate from, LocalDate to,
                                                                          Collection<OvertimeStatus> statuses,
                                                                          Pageable pageable);

    // Phiếu giữ chỗ của một người có khung chạm [from, to) (kiểm trùng).
    @Query("""
            select r from OvertimeRequest r
            where r.employeeId = :employeeId and r.status in :statuses and r.startAt < :to and r.endAt > :from
            """)
    List<OvertimeRequest> findOverlapping(@Param("employeeId") UUID employeeId, @Param("from") Instant from,
                                          @Param("to") Instant to,
                                          @Param("statuses") Collection<OvertimeStatus> statuses);

    List<OvertimeRequest> findByStatusAndStartAtLessThanEqual(OvertimeStatus status, Instant now);

    List<OvertimeRequest> findByStatusAndEndAtLessThanEqual(OvertimeStatus status, Instant now);
}
