package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayslipFeedback;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    // Khóa dòng thắc mắc khi xử lý để hai HR không xử lý chồng.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from PayslipFeedback f where f.id = :id")
    Optional<PayslipFeedback> lockById(UUID id);

    // Thắc mắc (DISPUTE) của một kỳ, mới nhất sau; allStatuses = true thì bỏ qua lọc trạng thái.
    @Query("""
            select f from PayslipFeedback f, Payslip p
            where p.id = f.payslipId and p.periodId = :periodId
              and f.kind = com.hrmworkforce.backend.modules.payroll.enums.FeedbackKind.DISPUTE
              and (:allStatuses = true or f.status = :status)
            order by f.createdAt, f.id
            """)
    Page<PayslipFeedback> disputes(UUID periodId, boolean allStatuses, FeedbackStatus status, Pageable pageable);
}
