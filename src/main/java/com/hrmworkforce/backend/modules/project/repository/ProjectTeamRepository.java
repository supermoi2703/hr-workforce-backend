package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.ProjectTeam;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectTeamRepository extends JpaRepository<ProjectTeam, UUID> {

    List<ProjectTeam> findByProjectId(UUID projectId);

    Optional<ProjectTeam> findByProjectIdAndWorkTeamId(UUID projectId, UUID workTeamId);

    long countByWorkTeamId(UUID workTeamId);
}
