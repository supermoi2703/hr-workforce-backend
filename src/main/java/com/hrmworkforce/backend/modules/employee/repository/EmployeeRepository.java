package com.hrmworkforce.backend.modules.employee.repository;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Set;
import java.util.UUID;

/** Chỉ dùng trong module employee. Module khác đi qua EmployeeQueryService. */
public interface EmployeeRepository extends JpaRepository<Employee, UUID>, JpaSpecificationExecutor<Employee> {

    @Query("select e.id from Employee e where e.teamId = :teamId")
    Set<UUID> findIdsByTeamId(@Param("teamId") UUID teamId);

    @Query("select e.id from Employee e where e.officeId = :officeId")
    Set<UUID> findIdsByOfficeId(@Param("officeId") UUID officeId);

    /** Tham số phải chuẩn hóa chữ thường trước (EmailUtils.normalize), như users.email. */
    boolean existsByWorkEmail(String workEmail);
}
