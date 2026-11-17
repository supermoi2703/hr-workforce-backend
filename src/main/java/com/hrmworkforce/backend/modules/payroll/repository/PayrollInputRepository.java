package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PayrollInputRepository extends JpaRepository<PayrollInput, UUID> {

    List<PayrollInput> findByPeriodIdAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(UUID periodId);

    List<PayrollInput> findByPeriodIdAndEmployeeIdInAndCurrentTrueOrderByEmployeeIdAscCreatedAtAscIdAsc(
            UUID periodId, Collection<UUID> employeeIds);

    List<PayrollInput> findByPeriodIdAndEmployeeIdOrderByCreatedAtAscIdAsc(UUID periodId, UUID employeeId);

    List<PayrollInput> findByPeriodIdAndEmployeeIdAndCurrentTrueOrderByCreatedAtAscIdAsc(UUID periodId,
                                                                                         UUID employeeId);

    boolean existsByPeriodIdAndEmployeeIdAndCodeAndCurrentTrue(UUID periodId, UUID employeeId, PayrollInputCode code);

    // Tóm tắt khoản nhập hiện hành của kỳ theo mã: số dòng và tổng tiền (null với mã tính theo giờ hoặc hệ số).
    @Query(value = """
            select i.code as code, count(*) as lines, sum(i.amount) as amount
            from payroll_inputs i where i.period_id = :periodId and i.is_current = true
            group by i.code order by i.code
            """, nativeQuery = true)
    List<CodeSummary> summaryByCode(UUID periodId);

    interface CodeSummary {
        String getCode();

        long getLines();

        java.math.BigDecimal getAmount();
    }
}
