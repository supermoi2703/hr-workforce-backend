package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.Sprint;
import com.hrmworkforce.backend.modules.project.enums.SprintStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SprintRepository extends JpaRepository<Sprint, UUID> {

    List<Sprint> findByProjectIdOrderByStartDateDesc(UUID projectId);

    Optional<Sprint> findByProjectIdAndStatus(UUID projectId, SprintStatus status);
}
