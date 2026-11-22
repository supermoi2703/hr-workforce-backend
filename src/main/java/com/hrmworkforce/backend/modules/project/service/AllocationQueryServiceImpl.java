package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.project.service.WorkloadViews.Membership;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationQueryServiceImpl implements AllocationQueryService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final EmployeeQueryService employeeQueryService;
    private final WorkloadService workloadService;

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
        List<EmployeeSummary> people = employeeQueryService.findByIds(employeeIds);
        return allocationsOf(workloadService.workload(people, from, to), from, to);
    }

    @Override
    public List<AllocationView> allocationsOf(Map<UUID, PersonWorkload> workloads, LocalDate from, LocalDate to) {
        if (workloads.isEmpty()) {
            return List.of();
        }
        List<ProjectMember> rows = memberRepository.findOverlappingWorkers(workloads.keySet(), from, to);
        Set<UUID> projectIds = new HashSet<>();
        rows.forEach(row -> projectIds.add(row.getProjectId()));
        workloads.values().forEach(load -> load.spreads().forEach(spread -> projectIds.add(spread.projectId())));
        Map<UUID, Project> running = projectRepository.findAllById(projectIds).stream()
                .filter(project -> !project.isClosed())
                .collect(Collectors.toMap(Project::getId, Function.identity()));
        Map<UUID, List<Membership>> memberships = rows.stream()
                .filter(row -> running.containsKey(row.getProjectId()))
                .map(row -> {
                    Project project = running.get(row.getProjectId());
                    LocalDate end = AllocationApplier.countedEnd(row.getToDate(), project.getEndDate());
                    return end != null && end.isBefore(row.getFromDate()) ? null
                            : Map.entry(row.getEmployeeId(),
                            new Membership(row.getProjectId(), row.getRole(), row.getFromDate(), end));
                })
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        int dayMinutes = workloadService.thresholds().dayMinutes();
        Function<UUID, String> codeOf = projectId -> {
            Project project = running.get(projectId);
            return project == null ? null : project.getCode();
        };
        List<AllocationView> result = new ArrayList<>();
        workloads.forEach((employeeId, load) -> result.addAll(WorkloadViews.allocationViews(employeeId, load,
                memberships.getOrDefault(employeeId, List.of()), codeOf, from, to, dayMinutes)));
        return result;
    }

    @Override
    public int allocatedPercentOn(UUID employeeId, LocalDate day) {
        return allocationsOf(employeeId, day, day).stream().mapToInt(AllocationView::percent).sum();
    }

    @Override
    public int allocationLimitPercent() {
        return 100;
    }
}
