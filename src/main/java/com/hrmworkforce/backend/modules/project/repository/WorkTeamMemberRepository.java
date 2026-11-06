package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.entity.WorkTeamMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkTeamMemberRepository extends JpaRepository<WorkTeamMember, UUID> {

    List<WorkTeamMember> findByWorkTeamId(UUID workTeamId);

    List<WorkTeamMember> findByWorkTeamIdIn(Collection<UUID> workTeamIds);

    Optional<WorkTeamMember> findByWorkTeamIdAndEmployeeId(UUID workTeamId, UUID employeeId);
}
