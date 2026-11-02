package com.hrmworkforce.backend.modules.attendance.repository;

import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AttendancePunchRepository extends JpaRepository<AttendancePunch, UUID> {

    Optional<AttendancePunch> findTopByEmployeeIdOrderByPunchedAtDesc(UUID employeeId);

    Page<AttendancePunch> findByWorkDateBetween(LocalDate from, LocalDate to, Pageable pageable);

    Page<AttendancePunch> findByEmployeeIdInAndWorkDateBetween(Collection<UUID> employeeIds, LocalDate from,
                                                               LocalDate to, Pageable pageable);
}
