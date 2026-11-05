package com.hrmworkforce.backend.modules.employee.repository;

import com.hrmworkforce.backend.modules.employee.entity.EmployeeSensitiveInfo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Chỉ dùng trong module employee. Module khác đi qua EmployeeSensitiveQueryService. */
public interface EmployeeSensitiveInfoRepository extends JpaRepository<EmployeeSensitiveInfo, UUID> {

    boolean existsByNationalIdAndEmployeeIdNot(String nationalId, UUID employeeId);

    boolean existsByTaxCodeAndEmployeeIdNot(String taxCode, UUID employeeId);
}
