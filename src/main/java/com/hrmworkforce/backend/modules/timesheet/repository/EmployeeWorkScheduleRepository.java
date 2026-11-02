package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.EmployeeWorkSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EmployeeWorkScheduleRepository extends JpaRepository<EmployeeWorkSchedule, UUID> {

    // Các dòng có hiệu lực ít nhất một ngày trong [from, to].
    @Query("""
            select s from EmployeeWorkSchedule s
            where s.employeeId in :employeeIds and s.effectiveFrom <= :to
              and (s.effectiveTo is null or s.effectiveTo > :from)
            order by s.effectiveFrom
            """)
    List<EmployeeWorkSchedule> findOverlapping(@Param("employeeIds") Collection<UUID> employeeIds,
                                               @Param("from") LocalDate from, @Param("to") LocalDate to);

    // Các dòng còn hiệu lực từ ngày day trở đi (đang dùng hoặc chưa tới ngày).
    @Query("""
            select s from EmployeeWorkSchedule s
            where s.employeeId = :employeeId and (s.effectiveTo is null or s.effectiveTo > :day)
            """)
    List<EmployeeWorkSchedule> findActiveFrom(@Param("employeeId") UUID employeeId, @Param("day") LocalDate day);

    List<EmployeeWorkSchedule> findTop20ByEmployeeIdOrderByEffectiveFromDesc(UUID employeeId);
}
