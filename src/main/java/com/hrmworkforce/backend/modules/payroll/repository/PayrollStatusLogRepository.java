package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayrollStatusLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PayrollStatusLogRepository extends JpaRepository<PayrollStatusLog, UUID> {

    List<PayrollStatusLog> findByPeriodIdOrderByCreatedAtAscIdAsc(UUID periodId);
}
