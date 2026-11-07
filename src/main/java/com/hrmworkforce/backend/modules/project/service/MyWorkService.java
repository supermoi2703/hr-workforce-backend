package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MyWorkItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MyWorkResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCard;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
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

// Việc của tôi trên mọi dự án, kèm năng lực và tải của tuần này.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MyWorkService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final TaskViews views;
    private final CapacityService capacityService;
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
        PersonDays days = capacityService.availability(self, monday, monday.plusDays(6)).get(me);
        int capacity = days == null ? 0 : days.capacity(monday, monday.plusDays(6));
        int load = tasks.stream().filter(t -> CapacityCalculator.countsInWeek(t.getDueDate(), today, monday))
                .mapToInt(Task::remaining).sum();
        return new MyWorkResponse(items, capacity, load);
    }
}
