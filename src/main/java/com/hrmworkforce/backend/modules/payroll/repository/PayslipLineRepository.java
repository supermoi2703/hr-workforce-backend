package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayslipLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PayslipLineRepository extends JpaRepository<PayslipLine, UUID> {

    List<PayslipLine> findByPayslipIdOrderBySortOrderAsc(UUID payslipId);
}
