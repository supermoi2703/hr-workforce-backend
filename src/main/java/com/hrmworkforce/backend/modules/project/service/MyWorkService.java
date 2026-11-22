package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MyWorkItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MyWorkResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCard;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Việc của tôi trên mọi dự án, kèm năng lực, tải và vùng của tuần này.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MyWorkService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final TaskViews views;
    private final WorkloadService workloadService;
    private final ProjectPeople people;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    public MyWorkResponse myWork() {
        UUID me = currentUser.requireEmployeeId();
        List<Task> tasks = taskRepository.openAssignedTo(List.of(me)).stream()
                .sorted(Comparator.comparing(Task::getDueDate, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        Map<UUID, Project> projects = projectRepository.findAllById(tasks.stream().map(Task::getProjectId).distinct().toList())
                .stream().collect(Collectors.toMap(Project::getId, Function.identity()));
        List<TaskCard> cards = views.cards(tasks);
        List<MyWorkItem> items = cards.stream().map(card -> {
            Project project = projects.get(tasks.stream().filter(t -> t.getId().equals(card.id())).findFirst()
                    .orElseThrow().getProjectId());
            return new MyWorkItem(card, project.getId(), project.getCode(), project.getName());
        }).toList();
        LocalDate today = LocalDate.now(clock);
        LocalDate monday = CapacityCalculator.mondayOf(today);
        List<EmployeeSummary> self = people.summaries(List.of(me));
        // Tải tuần này tính từ giờ task rải theo ngày (README mục 7.2), cùng nguồn với dashboard và lưới năng lực.
        WorkloadService.PersonWorkload load = workloadService.workload(self, monday, monday.plusDays(6)).get(me);
        WorkloadCalculator.WorkloadWeek week = load == null || load.assessment().weeks().isEmpty() ? null
                : load.assessment().weeks().getFirst();
        return new MyWorkResponse(items, week == null ? 0 : week.capacityMinutes(), week == null ? 0 : week.loadMinutes(),
                week == null ? WorkloadZone.GREEN : week.zone());
    }
}
