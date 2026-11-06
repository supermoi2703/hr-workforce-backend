package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationQueryServiceImpl implements AllocationQueryService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;

    @Override
    public List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to) {
        Objects.requireNonNull(employeeId, "employeeId");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        List<ProjectMember> rows = memberRepository.findOverlapping(employeeId, from, to).stream()
                .filter(row -> row.getAllocationPercent() != null)
                .toList();
        Map<UUID, Project> projects = projectRepository
                .findAllById(rows.stream().map(ProjectMember::getProjectId).distinct().toList()).stream()
                .filter(project -> !project.isClosed())
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        return rows.stream()
                .filter(row -> projects.containsKey(row.getProjectId()))
                .map(row -> new AllocationView(row.getProjectId(), projects.get(row.getProjectId()).getCode(),
                        row.getEmployeeId(), row.getRole(), row.getAllocationPercent(), row.getFromDate(),
                        row.getToDate()))
                .toList();
    }

    @Override
    public int allocatedPercentOn(UUID employeeId, LocalDate day) {
        return allocationsOf(employeeId, day, day).stream().mapToInt(AllocationView::percent).sum();
    }
}
