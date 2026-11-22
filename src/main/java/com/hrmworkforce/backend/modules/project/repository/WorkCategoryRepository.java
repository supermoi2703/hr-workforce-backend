package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.WorkCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkCategoryRepository extends JpaRepository<WorkCategory, UUID> {

    List<WorkCategory> findAllByOrderBySortOrderAscNameAsc();

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);
}
