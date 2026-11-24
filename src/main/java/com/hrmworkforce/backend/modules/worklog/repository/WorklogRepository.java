package com.hrmworkforce.backend.modules.worklog.repository;

import com.hrmworkforce.backend.modules.worklog.entity.Worklog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface WorklogRepository extends JpaRepository<Worklog, UUID> {

    List<Worklog> findByTaskIdOrderByWorkDateDescCreatedAtDesc(UUID taskId);

    // Các dòng của một người trong một ngày theo thứ tự tạo (dòng tạo sau nhận phần vượt trần trước).
    List<Worklog> findByEmployeeIdAndWorkDateOrderByCreatedAtAscIdAsc(UUID employeeId, LocalDate workDate);

    @Query("select coalesce(sum(w.minutes), 0) from Worklog w where w.employeeId = :employeeId and w.workDate = :day")
    int sumMinutes(@Param("employeeId") UUID employeeId, @Param("day") LocalDate day);
}
