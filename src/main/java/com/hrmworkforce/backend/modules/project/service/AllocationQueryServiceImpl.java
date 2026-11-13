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
import java.util.ArrayList;
import java.util.Collection;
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
    private final AllocationLimitChecker limitChecker;

    @Override
    public List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to) {
        Objects.requireNonNull(employeeId, "employeeId");
        return allocationsOf(List.of(employeeId), from, to);
    }

    @Override
    public List<AllocationView> allocationsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        Objects.requireNonNull(employeeIds, "employeeIds");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (employeeIds.isEmpty()) {
            return List.of();
        }
        List<ProjectMember> rows = memberRepository.findOverlappingWithPercent(employeeIds, from, to);
        Map<UUID, Project> running = projectRepository
                .findAllById(rows.stream().map(ProjectMember::getProjectId).distinct().toList()).stream()
                .filter(project -> !project.isClosed())
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        List<AllocationView> result = new ArrayList<>();
        for (ProjectMember row : rows) {
            Project project = running.get(row.getProjectId());
            if (project == null) {
                continue;
            }
            LocalDate end = AllocationLimit.countedEnd(row.getToDate(), project.getEndDate());
            if (end != null && (end.isBefore(row.getFromDate()) || end.isBefore(from))) {
                continue;
            }
            result.add(new AllocationView(row.getProjectId(), project.getCode(), row.getEmployeeId(), row.getRole(),
                    row.getAllocationPercent(), row.getFromDate(), end));
        }
        return result;
    }

    @Override
    public int allocatedPercentOn(UUID employeeId, LocalDate day) {
        return allocationsOf(employeeId, day, day).stream().mapToInt(AllocationView::percent).sum();
    }

    @Override
    public int allocationLimitPercent() {
        return limitChecker.limit();
    }
}
