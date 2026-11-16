package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayrollPeriod;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayrollPeriodRepository extends JpaRepository<PayrollPeriod, UUID> {

    Optional<PayrollPeriod> findByPeriodMonth(LocalDate periodMonth);

    // select ... for update: chuyển trạng thái và nhận việc tính chờ nhau, không ghi chồng.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PayrollPeriod p where p.periodMonth = :month")
    Optional<PayrollPeriod> lockByPeriodMonth(LocalDate month);

    // select ... for share: ghi khoản nhập chờ chuyển trạng thái đang giữ for update, và ngược lại.
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select p from PayrollPeriod p where p.periodMonth = :month")
    Optional<PayrollPeriod> shareLockByPeriodMonth(LocalDate month);

    List<PayrollPeriod> findByPeriodMonthBetweenOrderByPeriodMonth(LocalDate from, LocalDate to);

    // Có đơn duyệt đang chờ của kỳ (kỳ vẫn CALCULATED trong lúc chờ).
    @Query(value = """
            select count(*) > 0 from payroll_periods p
            join approval_requests r on r.id = p.approval_request_id
            where p.id = :periodId and r.status = 'PENDING'
            """, nativeQuery = true)
    boolean hasPendingApproval(UUID periodId);
}
