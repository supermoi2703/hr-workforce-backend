package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Suggestion;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.TaskSkill;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskSkillRepository;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Gợi ý người thay thế bằng luật (đặc tả mục 6.3). Chỉ xếp hạng, không tự giao. AI-3 thay phần xếp hạng sau này: mọi số
 dùng để xếp đều có trong response để PM tự đánh giá.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssigneeSuggestionService {

    private static final int WINDOW_WITHOUT_DUE_DAYS = 14;

    private final TaskService taskService;
    private final ProjectAccessService access;
    private final ProjectMemberRepository memberRepository;
    private final TaskSkillRepository taskSkillRepository;
    private final SkillQueryService skillQueryService;
    private final CapacityService capacityService;
    private final ProjectPeople people;
    private final Clock clock;

    public List<Suggestion> suggest(UUID taskId) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        LocalDate today = LocalDate.now(clock);
        LocalDate until = task.getDueDate() != null && !task.getDueDate().isBefore(today) ? task.getDueDate()
                : today.plusDays(WINDOW_WITHOUT_DUE_DAYS);
        List<UUID> candidateIds = memberRepository.findByProjectIdAndLeftOnIsNull(project.getId()).stream()
                .filter(m -> m.getRole() != ProjectRole.VIEWER)
                .map(ProjectMember::getEmployeeId)
                .filter(id -> !id.equals(task.getAssigneeEmployeeId())).toList();
        List<EmployeeSummary> candidates = people.summaries(candidateIds);
        Map<UUID, PersonDays> days = capacityService.availability(candidates, today, until);
        Map<UUID, List<Task>> open = capacityService.openByPerson(candidates);
        Set<UUID> required = taskSkillRepository.findByTaskId(taskId).stream().map(TaskSkill::getSkillId)
                .collect(Collectors.toSet());
        Map<UUID, List<EmployeeSkillView>> skills = candidateIds.isEmpty() ? Map.of() : skillQueryService.skillsOf(candidateIds);
        int need = task.remaining();
        return candidates.stream().map(e -> {
            PersonDays d = days.get(e.id());
            List<Task> tasks = open.getOrDefault(e.id(), List.of());
            int load = tasks.stream()
                    .filter(t -> t.getDueDate() == null ? false : !t.getDueDate().isAfter(until))
                    .mapToInt(Task::remaining).sum();
            int free = d.capacity(today, until) - load;
            int matched = (int) skills.getOrDefault(e.id(), List.of()).stream().map(EmployeeSkillView::skillId)
                    .filter(Objects::nonNull).filter(required::contains).count();
            return new Suggestion(ProjectPeople.toPerson(e), free, d.fullLeaveDays().contains(until),
                    d.leaveBetween(today, until).size(), matched, required.size(), tasks.size(), free >= need);
        }).sorted(Comparator.comparing(Suggestion::onLeaveOnDue)
                .thenComparing(Comparator.comparingInt(Suggestion::matchedSkills).reversed())
                .thenComparing(Comparator.comparingInt(Suggestion::freeMinutes).reversed())
                .thenComparing(s -> s.person().fullName())).toList();
    }
}
