package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.Office;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OfficeRepository extends JpaRepository<Office, UUID> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    /** Còn tồn tại và chưa ngừng dùng (OrgQueryService.*Exists). */
    boolean existsByIdAndActiveTrue(UUID id);

    List<Office> findAllByOrderByCodeAsc();

    List<Office> findAllByActiveOrderByCodeAsc(boolean active);
}
