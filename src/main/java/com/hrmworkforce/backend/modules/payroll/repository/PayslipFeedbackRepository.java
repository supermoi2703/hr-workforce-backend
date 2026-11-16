package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayslipFeedback;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface PayslipFeedbackRepository extends JpaRepository<PayslipFeedback, UUID> {

    Optional<PayslipFeedback> findByPayslipId(UUID payslipId);

    // Thắc mắc chưa xử lý của cả kỳ (chặn đóng kỳ).
    @Query(value = """
            select count(*) from payslip_feedback f join payslips p on p.id = f.payslip_id
            where p.period_id = :periodId and f.status = 'OPEN'
            """, nativeQuery = true)
    long countOpenByPeriodId(UUID periodId);
}
