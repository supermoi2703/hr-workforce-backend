package com.hrmworkforce.backend.modules.timesheet.repository;

import com.hrmworkforce.backend.modules.timesheet.entity.ShiftChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShiftChangeRequestRepository extends JpaRepository<ShiftChangeRequest, UUID> {

    Optional<ShiftChangeRequest> findFirstByEmployeeIdAndStatus(UUID employeeId, ShiftChangeStatus status);

    long countByEmployeeIdAndStatusAndEffectiveFromBetween(UUID employeeId, ShiftChangeStatus status,
                                                           LocalDate from, LocalDate to);

    List<ShiftChangeRequest> findTop20ByEmployeeIdOrderByCreatedAtDesc(UUID employeeId);
}
