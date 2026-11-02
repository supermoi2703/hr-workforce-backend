package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.Team;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamRepository extends JpaRepository<Team, UUID>, JpaSpecificationExecutor<Team> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    /** Còn tồn tại và chưa ngừng dùng (OrgQueryService.*Exists). */
    boolean existsByIdAndActiveTrue(UUID id);

    boolean existsByDepartment_IdAndActiveTrue(UUID departmentId);

    /** Nạp kèm phòng ban (response có mã, tên phòng ban) trong cùng truy vấn. */
    @Override
    @EntityGraph(attributePaths = "department")
    List<Team> findAll(Specification<Team> spec, Sort sort);

    @EntityGraph(attributePaths = "department")
    Optional<Team> findWithDepartmentById(UUID id);
}
