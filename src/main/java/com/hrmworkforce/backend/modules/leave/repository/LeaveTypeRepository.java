package com.hrmworkforce.backend.modules.leave.repository;

import com.hrmworkforce.backend.modules.leave.entity.LeaveType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LeaveTypeRepository extends JpaRepository<LeaveType, String> {

    List<LeaveType> findByActiveTrueOrderBySortOrder();
}
