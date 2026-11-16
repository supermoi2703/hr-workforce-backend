package com.hrmworkforce.backend.modules.payroll.repository;

import com.hrmworkforce.backend.modules.payroll.entity.PayrollInput;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
