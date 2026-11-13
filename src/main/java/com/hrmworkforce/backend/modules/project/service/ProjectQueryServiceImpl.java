package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectQueryServiceImpl implements ProjectQueryService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;

    @Override
    public Optional<ProjectSummary> find(UUID projectId) {
        return projectRepository.findById(Objects.requireNonNull(projectId, "projectId"))
                .map(ProjectQueryServiceImpl::toSummary);
    }

    @Override
    public List<ProjectSummary> findAll(Collection<UUID> projectIds) {
        Objects.requireNonNull(projectIds, "projectIds");
        if (projectIds.isEmpty()) {
            return List.of();
        }
        return projectRepository.findAllById(projectIds).stream().map(ProjectQueryServiceImpl::toSummary).toList();
    }

    @Override
    public Optional<UUID> projectManagerOn(UUID projectId, LocalDate day) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(day, "day");
        return memberRepository.findAllByProjectIdInAndRole(Set.of(projectId), ProjectRole.PM).stream()
                .filter(row -> row.isEffectiveOn(day))
                .map(row -> row.getEmployeeId())
                .findFirst();
    }

    @Override
    public Set<UUID> activeProjectManagersOf(UUID employeeId, LocalDate from, LocalDate to) {
        Objects.requireNonNull(employeeId, "employeeId");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return Set.copyOf(memberRepository.findManagersOfMember(employeeId, from, to, ProjectRole.MEMBER,
                ProjectRole.PM, ProjectStatus.ACTIVE));
    }

    private static ProjectSummary toSummary(Project project) {
        return new ProjectSummary(project.getId(), project.getCode(), project.getName(), project.getType(),
                project.isBillable(), project.getOwnerDepartmentId(), project.getOfficeId(), project.getStartDate(),
                project.getEndDate(), project.getStatus());
    }
}
