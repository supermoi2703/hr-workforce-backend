package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.TaskSkill;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TaskSkillRepository extends JpaRepository<TaskSkill, UUID> {

    List<TaskSkill> findByTaskId(UUID taskId);

    void deleteByTaskId(UUID taskId);
}
