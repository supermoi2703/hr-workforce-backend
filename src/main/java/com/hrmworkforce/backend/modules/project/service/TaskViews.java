package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCard;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.repository.TaskLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Đổi Task thành thẻ cho List, Board, Việc của tôi; gom tên người và cờ bị chặn một lần cho cả danh sách.
@Component
@RequiredArgsConstructor
class TaskViews {

    private final TaskLinkRepository linkRepository;
    private final ProjectPeople people;
    private final Clock clock;

    List<TaskCard> cards(Collection<Task> tasks) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        Map<UUID, Person> persons = people.of(tasks.stream().map(Task::getAssigneeEmployeeId).toList());
        Set<UUID> blocked = linkRepository.blockedAmong(tasks.stream().map(Task::getId).toList());
        LocalDate today = LocalDate.now(clock);
        return tasks.stream().map(t -> card(t, persons.get(t.getAssigneeEmployeeId()), blocked.contains(t.getId()), today))
                .toList();
    }

    TaskCard card(Task task) {
        return cards(List.of(task)).getFirst();
    }

    private static TaskCard card(Task t, Person assignee, boolean blocked, LocalDate today) {
        boolean overdue = t.getStatus().isOpen() && t.getDueDate() != null && t.getDueDate().isBefore(today);
        return new TaskCard(t.getId(), t.getTaskKey(), t.getTitle(), t.getType(), t.getStatus(), t.getPriority(), assignee,
                t.getDueDate(), t.getEstimateMinutes(), t.getRemainingMinutes(), t.getLoggedMinutes(), t.getSprintId(),
                t.getParentId(), blocked, overdue, t.isCommon(), t.getVersion());
    }
}
