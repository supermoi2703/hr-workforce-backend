package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssigneeSuggestions;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.OverloadedCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionCandidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SuggestionExclusions;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskSkillRepository;
import com.hrmworkforce.backend.modules.project.service.SuggestionRanker.Requirement;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Gợi ý người cho một việc (workload bước 4, README module project mục 7.3): thành viên dự án và người ngoài dự án có đủ
 * kỹ năng yêu cầu, xếp theo vùng tải nếu nhận việc này, kèm lý do. Chỉ gợi ý, không tự giao; người ngoài dự án phải được
 * đề xuất vào dự án (3.4) trước khi giao. Luật lọc, xếp, lý do ở {@link SuggestionRanker}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssigneeSuggestionService {

    /** Việc chưa đủ giờ hoặc ngày: xét tải hiện tại trong 2 tuần tới. */
    static final int WINDOW_WITHOUT_SCHEDULE_DAYS = 14;
    static final int DEFAULT_OUTSIDE_LIMIT = 10;
    static final int MAX_OUTSIDE_LIMIT = 50;
    private static final int MAX_OVERLOADED_SHOWN = 10;

    private final TaskService taskService;
    private final TaskRepository taskRepository;
    private final TaskViews taskViews;
    private final ProjectWorkAccess access;
    private final TaskSkillRepository taskSkillRepository;
    private final SkillQueryService skillQueryService;
    private final WorkloadService workloadService;
    private final ProjectPeople people;
    private final Clock clock;

    /**
     * Tiêu chí gợi ý. Ô prompt (bước 6) điền thêm trường ở đây rồi gọi cùng hàm.
     *
     * @param scope        tìm cả ngoài dự án hay chỉ trong dự án
     * @param officeId     chỉ lấy người ngoài dự án ở văn phòng này; null = mọi văn phòng
     * @param outsideLimit số người ngoài dự án trả về (1–50)
     */
    public record SuggestionCriteria(SuggestionScope scope, UUID officeId, int outsideLimit) {

        public static SuggestionCriteria of(SuggestionScope scope, UUID officeId, Integer outsideLimit) {
            int limit = outsideLimit == null ? DEFAULT_OUTSIDE_LIMIT
                    : Math.max(1, Math.min(MAX_OUTSIDE_LIMIT, outsideLimit));
            return new SuggestionCriteria(scope == null ? SuggestionScope.ALL : scope, officeId, limit);
        }
    }

    public AssigneeSuggestions suggest(UUID taskId, SuggestionCriteria criteria) {
        Task task = taskService.load(taskId);
        Project project = access.load(task.getProjectId());
        access.require(project, ProjectAction.EDIT_ANY_TASK);
        LocalDate today = LocalDate.now(clock);

        TaskSchedule schedule = taskViews.schedules(List.of(task)).getOrDefault(task.getId(), TaskSchedule.UNSCHEDULED);
        boolean scheduled = schedule.end() != null;
        boolean missingEstimate = task.remaining() <= 0;
        boolean withTask = scheduled && !missingEstimate;
        LocalDate from;
        LocalDate to;
        if (withTask) {
            from = schedule.start() == null || schedule.start().isBefore(today) ? today : schedule.start();
            to = schedule.end().isBefore(from) ? from : schedule.end();
        } else {
            from = today;
            to = today.plusDays(WINDOW_WITHOUT_SCHEDULE_DAYS - 1);
        }

        List<Requirement> requirements = taskSkillRepository.findByTaskId(taskId).stream()
                .map(skill -> new Requirement(skill.getSkillId(), skill.getMinLevel() == null ? 1 : skill.getMinLevel()))
                .toList();

        Set<UUID> workerIds = access.workers(project.getId()).stream().map(ProjectMember::getEmployeeId)
                .collect(Collectors.toSet());
        List<EmployeeSummary> members = people.summaries(workerIds).stream()
                .filter(person -> !person.id().equals(task.getAssigneeEmployeeId()))
                .filter(ProjectPeople::isAvailable).toList();

        boolean outsideNeedsSkills = criteria.scope() == SuggestionScope.ALL && requirements.isEmpty();
        List<EmployeeSummary> outsiders = List.of();
        if (criteria.scope() == SuggestionScope.ALL && !requirements.isEmpty()) {
            Set<UUID> matching = new HashSet<>(skillQueryService.employeesMatching(requirements.stream()
                    .map(requirement -> new SkillRequirement(requirement.skillId(), 1)).toList(), false));
            matching.removeAll(workerIds);
            if (task.getAssigneeEmployeeId() != null) {
                matching.remove(task.getAssigneeEmployeeId());
            }
            outsiders = matching.isEmpty() ? List.of() : people.summaries(matching).stream()
                    .filter(ProjectPeople::isAvailable)
                    .filter(person -> criteria.officeId() == null || criteria.officeId().equals(person.officeId()))
                    .toList();
        }

        List<EmployeeSummary> everyone = new ArrayList<>(members);
        everyone.addAll(outsiders);
        if (everyone.isEmpty()) {
            return new AssigneeSuggestions(scheduled, missingEstimate, outsideNeedsSkills, from, to, List.of(),
                    List.of(), 0, new SuggestionExclusions(0, 0, List.of()));
        }
        Map<UUID, List<EmployeeSkillView>> skills = skillQueryService.skillsOf(
                everyone.stream().map(EmployeeSummary::id).toList());
        Map<UUID, PersonWorkload> workloads = withTask
                ? workloadService.previewAll(everyone, new LoadItem(task.getId(), project.getId(), task.remaining(),
                schedule), from, to)
                : workloadService.workload(everyone, from, to);

        Set<UUID> memberIds = members.stream().map(EmployeeSummary::id).collect(Collectors.toSet());
        List<SuggestionRanker.Input> inputs = everyone.stream()
                .map(person -> new SuggestionRanker.Input(person, memberIds.contains(person.id()),
                        skills.getOrDefault(person.id(), List.of()), workloads.get(person.id())))
                .filter(input -> input.workload() != null)
                .toList();
        SuggestionRanker.Result result = SuggestionRanker.rank(inputs, requirements,
                new SuggestionRanker.Context(project.getId(), today, from, to, withTask ? schedule.end() : null,
                        taskKeys(project.getId(), workloads.values())));

        List<SuggestionCandidate> inProject = result.ranked().stream().filter(SuggestionCandidate::member).toList();
        List<SuggestionCandidate> outside = result.ranked().stream().filter(candidate -> !candidate.member()).toList();
        List<OverloadedCandidate> overloaded = result.overloaded();
        return new AssigneeSuggestions(scheduled, missingEstimate, outsideNeedsSkills, from, to, inProject,
                outside.stream().limit(criteria.outsideLimit()).toList(), outside.size(),
                new SuggestionExclusions(result.missingSkill(), overloaded.size(),
                        overloaded.stream().limit(MAX_OVERLOADED_SHOWN).toList()));
    }

    // Mã của các việc cùng dự án trong tải của ứng viên, để lý do "kết thúc trước khi bắt đầu" nêu được tên việc.
    private Map<UUID, String> taskKeys(UUID projectId, Iterable<PersonWorkload> workloads) {
        Set<UUID> ids = new HashSet<>();
        for (PersonWorkload workload : workloads) {
            for (Spread spread : workload.spreads()) {
                if (projectId.equals(spread.projectId()) && spread.taskId() != null) {
                    ids.add(spread.taskId());
                }
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> keys = new HashMap<>();
        taskRepository.findAllById(ids).forEach(found -> keys.put(found.getId(), found.getTaskKey()));
        keys.values().removeIf(Objects::isNull);
        return keys;
    }
}
