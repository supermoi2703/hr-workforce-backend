package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.Payslip;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayslipRepository extends JpaRepository<Payslip, UUID> {

    Optional<Payslip> findByPeriodIdAndEmployeeId(UUID periodId, UUID employeeId);

    List<Payslip> findByPeriodId(UUID periodId);

    List<Payslip> findByEmployeeIdOrderByCalculatedAtDesc(UUID employeeId);

    long countByPeriodId(UUID periodId);

    // Tính lại thay toàn bộ phiếu của kỳ: xóa phiếu kéo theo dòng phiếu (ON DELETE CASCADE).
    @Modifying
    @Query("delete from Payslip p where p.periodId = :periodId")
    int deleteByPeriodId(UUID periodId);
}
