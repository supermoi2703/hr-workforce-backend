package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.Department;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    /** Còn tồn tại và chưa ngừng dùng (OrgQueryService.*Exists). */
    boolean existsByIdAndActiveTrue(UUID id);

    List<Department> findAllByOrderByCodeAsc();

    List<Department> findAllByActiveOrderByCodeAsc(boolean active);

    /** Ban Giám đốc (tối đa một phòng, DB bảo đảm). */
    Optional<Department> findByExecutiveTrue();

    List<Department> findAllByHeadEmployeeId(UUID headEmployeeId);
}
