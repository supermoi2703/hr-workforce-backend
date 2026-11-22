package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.WorkCategorySkill;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkCategorySkillRepository extends JpaRepository<WorkCategorySkill, UUID> {

    List<WorkCategorySkill> findByWorkCategoryIdIn(Collection<UUID> categoryIds);

    void deleteByWorkCategoryId(UUID categoryId);
}
