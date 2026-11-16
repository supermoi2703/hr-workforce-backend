package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayslipMailLog;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipMailStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PayslipMailLogRepository extends JpaRepository<PayslipMailLog, UUID> {

    List<PayslipMailLog> findByPeriodId(UUID periodId);

    List<PayslipMailLog> findByPeriodIdAndStatus(UUID periodId, PayslipMailStatus status);

    // allEmployees = true thì bỏ qua lọc theo danh sách (employeeIds chỉ là chỗ giữ cho kiểu tham số).
    @Query("""
            select l from PayslipMailLog l
            where l.periodId = :periodId and (:allEmployees = true or l.employeeId in :employeeIds)
            order by l.employeeId
            """)
    Page<PayslipMailLog> page(UUID periodId, boolean allEmployees, Collection<UUID> employeeIds, Pageable pageable);

    @Query("""
            select l.status, count(l) from PayslipMailLog l
            where l.periodId = :periodId and (:allEmployees = true or l.employeeId in :employeeIds)
            group by l.status
            """)
    List<Object[]> countByStatus(UUID periodId, boolean allEmployees, Collection<UUID> employeeIds);
}
