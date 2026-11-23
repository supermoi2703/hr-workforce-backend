package com.hrmworkforce.backend.modules.attendance.repository;

import com.hrmworkforce.backend.modules.attendance.dto.DailyPunches;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendancePunchRepository extends JpaRepository<AttendancePunch, UUID> {

    Optional<AttendancePunch> findTopByEmployeeIdOrderByPunchedAtDesc(UUID employeeId);

    Page<AttendancePunch> findByWorkDateBetween(LocalDate from, LocalDate to, Pageable pageable);

    Page<AttendancePunch> findByEmployeeIdInAndWorkDateBetween(Collection<UUID> employeeIds, LocalDate from,
                                                               LocalDate to, Pageable pageable);

    @Query("""
            select new com.hrmworkforce.backend.modules.attendance.dto.DailyPunches(
                p.employeeId, p.workDate, min(p.punchedAt), max(p.punchedAt), count(p),
                sum(case when p.source = com.hrmworkforce.backend.modules.attendance.enums.PunchSource.WEB
                    then 1L else 0L end))
            from AttendancePunch p
            where p.employeeId in :employeeIds and p.workDate between :from and :to
            group by p.employeeId, p.workDate
            """)
    List<DailyPunches> summarizeByDay(@Param("employeeIds") Collection<UUID> employeeIds,
                                      @Param("from") LocalDate from, @Param("to") LocalDate to);

    List<AttendancePunch> findByEmployeeIdAndWorkDateOrderByPunchedAtAsc(UUID employeeId, LocalDate workDate);

    List<AttendancePunch> findByEmployeeIdAndPunchedAtGreaterThanEqualAndPunchedAtLessThanOrderByPunchedAtAsc(
            UUID employeeId, Instant from, Instant to);
}
