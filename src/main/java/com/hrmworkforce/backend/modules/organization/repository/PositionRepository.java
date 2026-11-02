package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.Position;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PositionRepository extends JpaRepository<Position, UUID> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    /** Còn tồn tại và chưa ngừng dùng (OrgQueryService.*Exists). */
    boolean existsByIdAndActiveTrue(UUID id);

    List<Position> findAllByOrderByCodeAsc();

    List<Position> findAllByActiveOrderByCodeAsc(boolean active);
}
